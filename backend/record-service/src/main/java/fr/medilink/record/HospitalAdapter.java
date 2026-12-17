package fr.medilink.record;

import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

@Component
class HospitalAdapter {
    private static final String SOAP_WSDL = "http://schemas.xmlsoap.org/wsdl/soap/";
    private static final String HOSPITAL = "urn:medilink:hospital:v1";
    private static final int MAX_XML_SIZE = 64 * 1024;
    private final String wsdl;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    HospitalAdapter(@Value("${HOSPITAL_WSDL:}") String wsdl) {
        this.wsdl = wsdl;
    }

    String reference(String patient) {
        if (wsdl.isBlank()) throw new ResponseStatusException(SERVICE_UNAVAILABLE, "Intégration hospitalière désactivée.");
        try {
            URI definition = URI.create(wsdl);
            var discovery = HttpRequest.newBuilder(definition).timeout(Duration.ofSeconds(3)).GET().build();
            var binding = exchange(discovery).getElementsByTagNameNS(SOAP_WSDL, "address").item(0);
            URI endpoint = definition.resolve(((Element) binding).getAttribute("location"));
            if (!sameOrigin(definition, endpoint)) throw new IOException("Unexpected SOAP endpoint origin");

            String payload = """
                    <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" xmlns:h="urn:medilink:hospital:v1">
                      <s:Body><h:GetPatientReference><h:patientId>%s</h:patientId></h:GetPatientReference></s:Body>
                    </s:Envelope>
                    """.formatted(java.util.UUID.fromString(patient));
            var call = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(4))
                    .header("Content-Type", "text/xml; charset=utf-8").header("SOAPAction", "\"GetPatientReference\"")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            var response = exchange(call).getElementsByTagNameNS(HOSPITAL, "reference");
            if (response.getLength() != 1) throw new IOException("Invalid SOAP response");
            String ref = response.item(0).getTextContent().strip();
            if (!ref.matches("[A-Za-z0-9_.-]{1,100}")) throw new IOException("Invalid hospital reference");
            return ref;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (Exception ex) {
            throw unavailable();
        }
    }

    private Document exchange(HttpRequest request) throws Exception {
        // ofByteArray completes under the request timeout, unlike a response body stream.
        var response = client.send(request, info -> new BoundedBody());
        if (response.statusCode() != 200) throw new IOException("SOAP response unavailable");
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        var builder = factory.newDocumentBuilder();
        builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
        try (InputStream xml = new ByteArrayInputStream(response.body())) {
            return builder.parse(xml);
        }
    }

    private static boolean sameOrigin(URI first, URI second) {
        return ("http".equals(first.getScheme()) || "https".equals(first.getScheme()))
                && first.getScheme().equals(second.getScheme()) && first.getHost() != null
                && first.getHost().equalsIgnoreCase(second.getHost()) && first.getPort() == second.getPort()
                && first.getUserInfo() == null && second.getUserInfo() == null;
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(SERVICE_UNAVAILABLE, "Le service hospitalier est indisponible.");
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final java.util.concurrent.CompletableFuture<byte[]> result = new java.util.concurrent.CompletableFuture<>();
        private final java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        private java.util.concurrent.Flow.Subscription subscription;

        public java.util.concurrent.CompletionStage<byte[]> getBody() { return result; }

        public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
        }

        public void onNext(java.util.List<java.nio.ByteBuffer> buffers) {
            for (var buffer : buffers) {
                if (buffer.remaining() > MAX_XML_SIZE - output.size()) {
                    subscription.cancel();
                    result.completeExceptionally(new IOException("XML response too large"));
                    return;
                }
                byte[] bytes = new byte[buffer.remaining()];
                buffer.get(bytes);
                output.writeBytes(bytes);
            }
            subscription.request(1);
        }

        public void onError(Throwable failure) { result.completeExceptionally(failure); }
        public void onComplete() { result.complete(output.toByteArray()); }
    }
}
