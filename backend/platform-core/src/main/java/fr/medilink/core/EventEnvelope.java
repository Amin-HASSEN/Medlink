package fr.medilink.core;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

public record EventEnvelope(UUID eventId, String type, int version, Instant occurredAt, String correlationId,
                            JsonNode payload) {
    public static final String EXCHANGE = "medilink.events";
    public static final String DLX = "medilink.dlx";
    public static final String BOOKED = "appointment.booked";
    public static final String CONFIRMED = "appointment.confirmed";
    public static final String CANCELLED = "appointment.cancelled";
    public static final String COMPLETED = "consultation.completed";
    public static final String RECORD_ACCESSED = "record.accessed";

    public static String typeFor(String key) {
        return switch (key) {
            case BOOKED -> "AppointmentBooked";
            case CONFIRMED -> "AppointmentConfirmed";
            case CANCELLED -> "AppointmentCancelled";
            case COMPLETED -> "ConsultationCompleted";
            case RECORD_ACCESSED -> "RecordAccessed";
            default -> throw new IllegalArgumentException("Unknown event routing key");
        };
    }
}
