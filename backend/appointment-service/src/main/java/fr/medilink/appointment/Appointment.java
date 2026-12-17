package fr.medilink.appointment;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "appointments")
class Appointment {
    @Id String id;
    String slotId;
    String doctorId;
    String patientId;
    Instant startsAt;
    Instant endsAt;
    @Enumerated(EnumType.STRING)
    Status status;
    Instant createdAt;

    protected Appointment() {}

    Appointment(String doctor, String patient, SchedulingService.Slot slot) {
        id = UUID.randomUUID().toString();
        slotId = slot.id();
        doctorId = doctor;
        patientId = patient;
        startsAt = slot.startsAt();
        endsAt = slot.endsAt();
        status = Status.PENDING;
        createdAt = Instant.now();
    }

    enum Status { PENDING, CONFIRMED, CANCELLED, COMPLETED, NO_SHOW }

    View view(String doctorName, boolean videoAvailable) {
        return new View(id, slotId, doctorId, patientId, startsAt, endsAt, status, doctorName, videoAvailable);
    }

    record View(String id, String slotId, String doctorId, String patientId, Instant startsAt, Instant endsAt,
                Status status, String doctorName, boolean videoAvailable) {}
}
