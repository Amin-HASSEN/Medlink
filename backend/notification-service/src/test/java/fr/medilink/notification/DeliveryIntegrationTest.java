package fr.medilink.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.medilink.core.EventEnvelope;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class DeliveryIntegrationTest {
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");
    @Container static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1-management-alpine");
    @Autowired RabbitTemplate rabbit;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry p) {
        p.add("DB_URL", MYSQL::getJdbcUrl);
        p.add("DB_USER", MYSQL::getUsername);
        p.add("DB_PASSWORD", MYSQL::getPassword);
        p.add("spring.rabbitmq.host", RABBIT::getHost);
        p.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        p.add("RABBITMQ_USER", RABBIT::getAdminUsername);
        p.add("RABBITMQ_PASSWORD", RABBIT::getAdminPassword);
    }

    @Test
    void duplicateDeliveryIsProcessedOnceAndPoisonDeliveryGoesToDeadLetterQueue() throws Exception {
        var patient = UUID.randomUUID();
        var details = new NotificationDelivery.AppointmentEvent(UUID.randomUUID(), patient, UUID.randomUUID(),
                Instant.now().plus(Duration.ofDays(3)));
        var good = new EventEnvelope(UUID.randomUUID(), "AppointmentBooked", 1, Instant.now(), "integration", json.valueToTree(details));
        publish(good);
        publish(good);

        var invalid = new EventEnvelope(UUID.randomUUID(), "AppointmentBooked", 1, Instant.now(), "integration",
                json.createObjectNode().put("controlledFailure", true));
        publish(invalid);

        Message dead = rabbit.receive(BrokerTopology.DEAD, 20_000);
        assertThat(dead).isNotNull();
        assertThat(json.readValue(dead.getBody(), EventEnvelope.class).eventId()).isEqualTo(invalid.eventId());
        assertThat(dead.getMessageProperties().getXDeathHeader()).hasSize(1);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM processed_events WHERE event_id=?", Integer.class,
                good.eventId().toString())).isEqualTo(1);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_id=?", Integer.class,
                good.eventId().toString())).isEqualTo(2);
    }

    private void publish(EventEnvelope event) throws Exception {
        var properties = new MessageProperties();
        properties.setContentType("application/json");
        properties.setMessageId(event.eventId().toString());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        rabbit.send(EventEnvelope.EXCHANGE, EventEnvelope.BOOKED, new Message(json.writeValueAsBytes(event), properties));
    }
}
