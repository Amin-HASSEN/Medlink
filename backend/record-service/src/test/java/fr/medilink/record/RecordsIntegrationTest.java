package fr.medilink.record;

import static org.assertj.core.api.Assertions.*;

import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {"spring.rabbitmq.dynamic=false", "OUTBOX_POLL_MS=86400000",
        "RABBITMQ_USER=test", "RABBITMQ_PASSWORD=test", "spring.rabbitmq.port=1"})
@Testcontainers(disabledWithoutDocker = true)
class RecordsIntegrationTest {
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4").withCommand("--skip-log-bin");
    @Autowired Records records;
    @Autowired JdbcTemplate db;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry p) {
        p.add("DB_URL", MYSQL::getJdbcUrl);
        p.add("DB_USER", MYSQL::getUsername);
        p.add("DB_PASSWORD", MYSQL::getPassword);
        p.add("RECORD_KEYS", () -> "test:" + Base64.getEncoder().encodeToString(new byte[32]));
        p.add("RECORD_ACTIVE_KEY", () -> "test");
    }

    @Test
    void ownerCanReadOtherPatientAndDoctorWithoutConsentAreDeniedAndAudited() {
        Jwt owner = jwt("PATIENT");
        Jwt other = jwt("PATIENT");
        Jwt doctor = jwt("DOCTOR");
        String patient = owner.getSubject();
        var written = records.create(owner, access(owner), patient,
                new RecordController.Input(MedicalRecord.Kind.ALLERGY, "Test", "Données fictives", null, null));
        String id = written.entry().id();
        assertThat(records.read(owner, access(owner), patient, id).text()).isEqualTo("Données fictives");
        assertThatThrownBy(() -> records.read(other, access(other), patient, id)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> records.read(doctor, access(doctor), patient, id)).isInstanceOf(ResponseStatusException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM record_audit WHERE record_id=? AND succeeded=FALSE", Integer.class, id))
                .isEqualTo(2);
        assertThatThrownBy(() -> db.update("DELETE FROM record_audit WHERE record_id=?", id)).isInstanceOf(DataAccessException.class);
    }

    private Jwt jwt(String role) {
        return Jwt.withTokenValue("test").header("alg", "RS256").subject(UUID.randomUUID().toString()).claim("role", role).build();
    }

    private RecordAudit.Access access(Jwt jwt) {
        return new RecordAudit.Access(jwt.getSubject(), jwt.getClaimAsString("role"), "127.0.0.1", "TEST");
    }
}
