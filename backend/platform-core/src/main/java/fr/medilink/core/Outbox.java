package fr.medilink.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
public class Outbox {
    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;
    private final ObjectMapper json;

    public Outbox(JdbcTemplate jdbc, RabbitTemplate rabbit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.json = json;
    }

    @Bean
    TopicExchange eventExchange() {
        return new TopicExchange(EventEnvelope.EXCHANGE, true, false);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void store(String key, Object safePayload) {
        var event = new EventEnvelope(UUID.randomUUID(), EventEnvelope.typeFor(key), 1, Instant.now(),
                WebSupport.correlation(), json.valueToTree(safePayload));
        try {
            jdbc.update("INSERT INTO event_outbox (id,routing_key,body) VALUES (?,?,?)",
                    event.eventId().toString(), key, json.writeValueAsBytes(event));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Cannot serialize event", ex);
        }
    }

    @Scheduled(fixedDelayString = "${OUTBOX_POLL_MS:500}")
    @Transactional
    public void publishNext() {
        var entries = jdbc.query("""
                SELECT id,routing_key,body,attempts FROM event_outbox
                WHERE next_attempt <= CURRENT_TIMESTAMP(6)
                ORDER BY next_attempt,id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (row, n) -> new Pending(row.getString("id"), row.getString("routing_key"),
                row.getBytes("body"), row.getInt("attempts")));
        if (entries.isEmpty()) return;
        var entry = entries.get(0);
        var confirm = new CorrelationData(entry.id());
        try {
            var properties = new MessageProperties();
            properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            properties.setMessageId(entry.id());
            var message = new org.springframework.amqp.core.Message(entry.body(), properties);
            rabbit.send(EventEnvelope.EXCHANGE, entry.routingKey(), message, confirm);
            if (!confirm.getFuture().get(3, TimeUnit.SECONDS).isAck() || confirm.getReturned() != null) {
                throw new IllegalStateException("Event was not routed and confirmed");
            }
            jdbc.update("DELETE FROM event_outbox WHERE id=?", entry.id());
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            int delay = Math.min(300, 1 << Math.min(9, entry.attempts()));
            jdbc.update("""
                    UPDATE event_outbox SET attempts=attempts+1,
                    next_attempt=TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(6)) WHERE id=?
                    """, delay, entry.id());
            LoggerFactory.getLogger(Outbox.class).warn("Outbox will retry event {} ({})", entry.id(),
                    ex.getClass().getSimpleName());
        }
    }

    private record Pending(String id, String routingKey, byte[] body, int attempts) {}
}
