package fr.medilink.notification;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "notifications")
class Notification {
    @Id String id;
    String recipientId;
    String appointmentId;
    String kind;
    String eventId;
    Instant startsAt;
    Instant createdAt;
    Instant readAt;

    protected Notification() {}

    View view() {
        return new View(id, appointmentId, kind, startsAt, createdAt, readAt);
    }

    record View(String id, String appointmentId, String kind, Instant startsAt, Instant createdAt, Instant readAt) {}
}
