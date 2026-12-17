package fr.medilink.appointment;

import static fr.medilink.core.WebSupport.require;
import static org.springframework.http.HttpStatus.*;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class VideoService {
    private final URI base;
    private final String domain;
    private final String issuer;
    private final MACSigner signer;

    VideoService(@Value("${JITSI_BASE_URL:}") String baseUrl, @Value("${JITSI_DOMAIN:}") String domain,
                 @Value("${JITSI_APP_ID:}") String issuer, @Value("${JITSI_APP_SECRET:}") String secret)
            throws com.nimbusds.jose.KeyLengthException {
        this.domain = domain;
        this.issuer = issuer;
        if (baseUrl.isBlank() && domain.isBlank() && issuer.isBlank() && secret.isBlank()) {
            base = null;
            signer = null;
            return;
        }
        URI uri = URI.create(baseUrl);
        if (!"https".equals(uri.getScheme()) || !domain.equals(uri.getHost()) || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null || issuer.isBlank()) {
            throw new IllegalArgumentException("Jitsi requires a matching HTTPS domain and JWT credentials");
        }
        base = uri;
        signer = new MACSigner(secret);
    }

    boolean available(Appointment appointment) {
        return base != null && appointment.status == Appointment.Status.CONFIRMED
                && !Instant.now().isBefore(appointment.startsAt.minusSeconds(600))
                && Instant.now().isBefore(appointment.endsAt);
    }

    Join join(Appointment a, String subject) {
        require(base != null, SERVICE_UNAVAILABLE, "La vidéo est indisponible.");
        require(available(a), CONFLICT, "La salle ouvre dix minutes avant une consultation confirmée.");
        String room = "ml-" + a.id;
        Instant now = Instant.now();
        Instant expiry = now.plusSeconds(90).isBefore(a.endsAt) ? now.plusSeconds(90) : a.endsAt;
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256),
                new JWTClaimsSet.Builder().issuer(issuer).audience("jitsi").subject(domain)
                        .claim("room", room).claim("context", Map.of("user",
                                Map.of("id", subject, "name", subject.equals(a.doctorId) ? "Médecin" : "Patient")))
                        .notBeforeTime(Date.from(now.minusSeconds(5))).expirationTime(Date.from(expiry)).build());
        try {
            jwt.sign(signer);
            return new Join(base.toString().replaceAll("/+$", "") + "/" + room + "?jwt=" + jwt.serialize(), expiry);
        } catch (com.nimbusds.jose.JOSEException ex) {
            throw new IllegalStateException("Jitsi token signing failed", ex);
        }
    }

    record Join(String url, Instant expiresAt) {}
}
