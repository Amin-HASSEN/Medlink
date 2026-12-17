package fr.medilink.gateway;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayIntegrationTest {
    private static final HttpServer BACKEND = start();
    @LocalServerPort int port;
    @MockitoBean ReactiveJwtDecoder decoder;

    @DynamicPropertySource
    static void upstream(DynamicPropertyRegistry registry) {
        registry.add("APPOINTMENT_URL", () -> "http://127.0.0.1:" + BACKEND.getAddress().getPort());
    }

    @AfterAll
    static void close() {
        BACKEND.stop(0);
    }

    @Test
    void publicDirectoryProxiesButProtectedAndInternalRoutesAreGuarded() {
        var client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
        client.get().uri("/api/doctors").exchange().expectStatus().isOk()
                .expectHeader().exists("X-Correlation-ID").expectBody(String.class).isEqualTo("/api/doctors");
        client.get().uri("/api/appointments").exchange().expectStatus().isUnauthorized();
        client.get().uri("/internal/jwks").exchange().expectStatus().isNotFound();
        when(decoder.decode("test-patient")).thenReturn(Mono.just(Jwt.withTokenValue("test-patient").header("alg", "RS256")
                .subject(UUID.randomUUID().toString()).claim("role", "PATIENT").build()));
        client.get().uri("/api/doctors/me/profile").headers(h -> h.setBearerAuth("test-patient"))
                .exchange().expectStatus().isForbidden();
        client.get().uri("/api/appointments").headers(h -> h.setBearerAuth("test-patient"))
                .exchange().expectStatus().isOk();
    }

    private static HttpServer start() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api", exchange -> {
                var body = exchange.getRequestURI().getPath().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(body);
                }
            });
            server.start();
            return server;
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
