package fr.medilink.appointment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

class VideoServiceTest {
    @Test
    void issuesABriefRoomScopedTokenOnlyToAppointmentParticipants() throws Exception {
        String secret = "synthetic-jitsi-test-secret-123456789012";
        var video = new VideoService("https://video.example.test", "video.example.test", "medilink", secret);
        Instant now = Instant.now();
        String patient = UUID.randomUUID().toString();
        var appointment = new Appointment(UUID.randomUUID().toString(), patient,
                new SchedulingService.Slot(UUID.randomUUID().toString(), now.plusSeconds(120), now.plusSeconds(1800)));
        assertThat(video.available(appointment)).isFalse();
        appointment.status = Appointment.Status.CONFIRMED;

        var appointments = mock(AppointmentRepository.class);
        when(appointments.findById(appointment.id)).thenReturn(java.util.Optional.of(appointment));
        var scheduling = new SchedulingService(null, appointments, null, null, video);

        var join = scheduling.join(appointment.id, user(patient));
        var uri = URI.create(join.url());
        var parsed = SignedJWT.parse(uri.getQuery().substring("jwt=".length()));
        assertThat(parsed.verify(new MACVerifier(secret))).isTrue();
        assertThat(parsed.getJWTClaimsSet().getStringClaim("room")).isEqualTo("ml-" + appointment.id);
        assertThat(parsed.getJWTClaimsSet().getSubject()).isEqualTo("video.example.test");
        assertThat(join.expiresAt()).isBetween(now, now.plusSeconds(100));
        assertThatThrownBy(() -> scheduling.join(appointment.id, user(UUID.randomUUID().toString())))
                .isInstanceOf(ResponseStatusException.class);
    }

    private Jwt user(String subject) {
        return Jwt.withTokenValue("test").header("alg", "RS256").subject(subject).build();
    }
}
