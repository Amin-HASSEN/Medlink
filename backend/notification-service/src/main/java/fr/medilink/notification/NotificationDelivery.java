package fr.medilink.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.medilink.core.EventEnvelope;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class NotificationDelivery {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    NotificationDelivery(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @RabbitListener(queues = BrokerTopology.APPOINTMENTS)
    @Transactional
    public void consume(Message message) {
        String key = message.getMessageProperties().getReceivedRoutingKey();
        EventEnvelope event;
        AppointmentEvent details;
        try {
            event = json.readValue(message.getBody(), EventEnvelope.class);
            if (event.eventId() == null || event.version() != 1 || event.occurredAt() == null
                    || event.correlationId() == null || !event.correlationId().matches("[A-Za-z0-9_-]{1,64}")
                    || !EventEnvelope.typeFor(key).equals(event.type())) {
                throw new IllegalArgumentException("Invalid envelope");
            }
            details = json.treeToValue(event.payload(), AppointmentEvent.class);
            if (details == null || details.appointmentId() == null || details.doctorId() == null
                    || details.patientId() == null || details.startsAt() == null) {
                throw new IllegalArgumentException("Invalid appointment event");
            }
        } catch (Exception ex) {
            String messageId = message.getMessageProperties().getMessageId();
            String safeId = messageId != null && messageId.matches("[0-9a-f-]{36}") ? messageId : "without-id";
            LoggerFactory.getLogger(NotificationDelivery.class).warn("Rejected invalid appointment event {}", safeId);
            throw new IllegalArgumentException("Invalid appointment event");
        }
        int accepted = db.update("INSERT IGNORE INTO processed_events (event_id,event_type) VALUES (?,?)",
                event.eventId().toString(), event.type());
        if (accepted == 0) return;

        String kind = switch (key) {
            case EventEnvelope.BOOKED -> "BOOKED";
            case EventEnvelope.CONFIRMED -> "CONFIRMED";
            case EventEnvelope.CANCELLED -> "CANCELLED";
            case EventEnvelope.COMPLETED -> "COMPLETED";
            default -> throw new IllegalArgumentException("Unknown appointment event");
        };
        // Stable ordering avoids lock inversions even if one user is repeated in the envelope.
        var recipients = new LinkedHashSet<>(List.of(details.patientId(), details.doctorId()).stream().sorted().toList());
        for (UUID recipient : recipients) {
            persist(recipient.toString(), details.appointmentId().toString(), kind, event.eventId().toString(), details.startsAt());
            if (key.equals(EventEnvelope.CONFIRMED)) {
                reminder(recipient, details, false);
            } else if (key.equals(EventEnvelope.CANCELLED) || key.equals(EventEnvelope.COMPLETED)) {
                reminder(recipient, details, true);
            }
        }
        LoggerFactory.getLogger(NotificationDelivery.class).info("Processed event {}", event.eventId());
    }

    private void reminder(UUID recipient, AppointmentEvent event, boolean cancelled) {
        String update = cancelled ? "finished=TRUE" : "finished=finished";
        db.update("""
                INSERT INTO reminders (appointment_id,recipient_id,starts_at,due_at,finished) VALUES (?,?,?,?,?)
                ON DUPLICATE KEY UPDATE
                """ + " " + update, event.appointmentId().toString(), recipient.toString(), Timestamp.from(event.startsAt()),
                Timestamp.from(event.startsAt().minusSeconds(86_400)), cancelled);
    }

    @Scheduled(fixedDelayString = "${REMINDER_POLL_MS:15000}")
    @Transactional
    public void sendDueReminders() {
        var due = db.query("""
                SELECT appointment_id,recipient_id,starts_at FROM reminders
                WHERE finished=FALSE AND due_at<=CURRENT_TIMESTAMP(6)
                ORDER BY due_at LIMIT 50 FOR UPDATE SKIP LOCKED
                """, (r,n) -> new Due(r.getString(1), r.getString(2), r.getTimestamp(3).toInstant()));
        for (var item : due) {
            if (item.start().isAfter(Instant.now())) {
                persist(item.recipient(), item.appointment(), "REMINDER", null, item.start());
            }
            db.update("UPDATE reminders SET finished=TRUE WHERE appointment_id=? AND recipient_id=?",
                    item.appointment(), item.recipient());
        }
    }

    private void persist(String recipient, String appointment, String kind, String eventId, Instant startsAt) {
        db.update("""
                INSERT INTO notifications (id,recipient_id,appointment_id,kind,event_id,starts_at) VALUES (?,?,?,?,?,?)
                """, UUID.randomUUID().toString(), recipient, appointment, kind, eventId, Timestamp.from(startsAt));
    }

    record AppointmentEvent(UUID appointmentId, UUID patientId, UUID doctorId, Instant startsAt) {}
    private record Due(String appointment, String recipient, Instant start) {}
}
