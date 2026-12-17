package fr.medilink.appointment;

import static org.assertj.core.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {"spring.rabbitmq.dynamic=false", "OUTBOX_POLL_MS=86400000",
        "RABBITMQ_USER=test", "RABBITMQ_PASSWORD=test", "spring.rabbitmq.port=1"})
@Testcontainers(disabledWithoutDocker = true)
class BookingIntegrationTest {
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");
    @Autowired SchedulingService scheduling;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry p) {
        p.add("DB_URL", MYSQL::getJdbcUrl);
        p.add("DB_USER", MYSQL::getUsername);
        p.add("DB_PASSWORD", MYSQL::getPassword);
    }

    @Test
    void twoPatientsCannotBookTheSameSlot() throws Exception {
        var fixture = fixture();
        var race = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Object> attempt = () -> {
            race.await(10, TimeUnit.SECONDS);
            try {
                return scheduling.book(UUID.randomUUID().toString(), UUID.randomUUID().toString(), fixture.doctor(), fixture.slot());
            } catch (ResponseStatusException ex) {
                return ex.getStatusCode();
            }
        };
        try {
            var first = pool.submit(attempt);
            var second = pool.submit(attempt);
            race.countDown();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .anyMatch(Appointment.View.class::isInstance).contains(HttpStatus.CONFLICT);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM appointments WHERE doctor_id=?", Integer.class,
                    fixture.doctor())).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void bookingReplayReturnsSameRowAndOverlappingAvailabilityFails() {
        var fixture = fixture();
        String patient = UUID.randomUUID().toString();
        String key = UUID.randomUUID().toString();
        var first = scheduling.book(patient, key, fixture.doctor(), fixture.slot());
        assertThat(scheduling.book(patient, key, fixture.doctor(), fixture.slot()).id()).isEqualTo(first.id());
        assertThatThrownBy(() -> scheduling.addSlot(fixture.doctor(), first.startsAt().plusSeconds(60),
                first.endsAt().plusSeconds(60))).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM event_outbox WHERE body LIKE ?", Integer.class,
                "%" + first.id() + "%")).isEqualTo(1);
    }

    private Fixture fixture() {
        String doctor = UUID.randomUUID().toString();
        var specialty = UUID.fromString("a37d039c-80b4-4bee-9426-c60b801951f0");
        scheduling.updateDoctor(doctor, new SchedulingController.DoctorInput("Dr Exemple", specialty, "Clinique", "Ville", "", true));
        Instant start = Instant.now().plusSeconds(86400);
        return new Fixture(doctor, scheduling.addSlot(doctor, start, start.plusSeconds(1800)).id());
    }

    private record Fixture(String doctor, String slot) {}
}
