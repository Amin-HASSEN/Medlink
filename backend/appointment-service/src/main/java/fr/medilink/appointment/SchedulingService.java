package fr.medilink.appointment;

import static fr.medilink.core.WebSupport.require;
import static org.springframework.http.HttpStatus.*;

import fr.medilink.core.EventEnvelope;
import fr.medilink.core.Outbox;
import fr.medilink.core.WebSupport;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class SchedulingService {
    private static final String DIRECTORY = """
            SELECT d.id,d.name,d.specialty_id,s.name specialty,d.clinic,d.city,d.bio,d.listed
            FROM doctors d JOIN specialties s ON s.id=d.specialty_id
            """;
    private static final RowMapper<Profile> PROFILE = (r,n) -> new Profile(r.getString("id"), r.getString("name"),
            r.getString("specialty_id"), r.getString("specialty"), r.getString("clinic"), r.getString("city"),
            r.getString("bio"), r.getBoolean("listed"));
    private static final RowMapper<Slot> SLOT = (r,n) -> new Slot(r.getString("id"),
            r.getTimestamp("starts_at").toInstant(), r.getTimestamp("ends_at").toInstant());

    private final DoctorRepository doctors;
    private final AppointmentRepository appointments;
    private final JdbcTemplate db;
    private final Outbox outbox;
    private final VideoService video;

    SchedulingService(DoctorRepository doctors, AppointmentRepository appointments, JdbcTemplate db,
                      Outbox outbox, VideoService video) {
        this.doctors = doctors;
        this.appointments = appointments;
        this.db = db;
        this.outbox = outbox;
        this.video = video;
    }

    List<Profile> directory(String search, String specialty, int page) {
        String query = "%" + search.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return db.query(DIRECTORY + """
                WHERE d.listed=TRUE AND (?='' OR d.specialty_id=?)
                AND CONCAT(d.name,' ',d.city,' ',s.name) LIKE ? ESCAPE '!'
                ORDER BY d.name,d.id LIMIT 60 OFFSET ?
                """, PROFILE, specialty, specialty, query, page * 60);
    }

    Profile profile(String id, boolean publicOnly) {
        return db.query(DIRECTORY + " WHERE d.id=? AND (?=FALSE OR d.listed=TRUE)", PROFILE, id, publicOnly)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Profil introuvable."));
    }

    @Transactional
    Profile updateDoctor(String id, SchedulingController.DoctorInput input) {
        require(db.queryForObject("SELECT COUNT(*) FROM specialties WHERE id=?", Integer.class,
                input.specialtyId().toString()) == 1, BAD_REQUEST, "Spécialité inconnue.");
        Doctor doctor = doctors.lock(id).orElseGet(() -> new Doctor(id));
        doctor.update(input);
        doctors.saveAndFlush(doctor);
        return profile(id, false);
    }

    List<Specialty> specialties() {
        return db.query("SELECT id,name FROM specialties ORDER BY name", (r,n) -> new Specialty(r.getString(1), r.getString(2)));
    }

    Specialty saveSpecialty(String id, String name) {
        if (id == null) {
            id = UUID.randomUUID().toString();
            db.update("INSERT INTO specialties (id,name) VALUES (?,?)", id, name.strip());
        } else {
            require(db.update("UPDATE specialties SET name=? WHERE id=?", name.strip(), id) == 1,
                    NOT_FOUND, "Spécialité inconnue.");
        }
        return new Specialty(id, name.strip());
    }

    void removeSpecialty(String id) {
        require(db.update("DELETE FROM specialties WHERE id=?", id) == 1, NOT_FOUND, "Spécialité inconnue.");
    }

    List<Slot> slots(String id, boolean publicOnly) {
        if (publicOnly) profile(id, true);
        return db.query("""
                SELECT s.id,s.starts_at,s.ends_at FROM availability_slots s
                WHERE s.doctor_id=? AND s.starts_at>CURRENT_TIMESTAMP(6)
                """ + (publicOnly ? " AND NOT EXISTS (SELECT 1 FROM appointments a WHERE a.active_slot=s.id)" : "")
                + " ORDER BY s.starts_at LIMIT 180", SLOT, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Slot addSlot(String doctorId, Instant start, Instant end) {
        lockDoctor(doctorId);
        start = start.truncatedTo(ChronoUnit.MICROS);
        end = end.truncatedTo(ChronoUnit.MICROS);
        Duration length = Duration.between(start, end);
        Instant now = Instant.now();
        require(start.isAfter(now) && start.isBefore(now.plus(180, ChronoUnit.DAYS))
                && length.compareTo(Duration.ofMinutes(15)) >= 0 && length.compareTo(Duration.ofHours(2)) <= 0,
                BAD_REQUEST, "Choisissez un créneau futur de 15 à 120 minutes, dans les six prochains mois.");
        var count = db.queryForObject("""
                SELECT count(*) FROM availability_slots WHERE doctor_id=? AND starts_at<? AND ends_at>?
                """, Long.class, doctorId, Timestamp.from(end), Timestamp.from(start));
        require(count == 0, CONFLICT, "Ce créneau chevauche une disponibilité.");
        String id = UUID.randomUUID().toString();
        db.update("INSERT INTO availability_slots (id,doctor_id,starts_at,ends_at) VALUES (?,?,?,?)",
                id, doctorId, Timestamp.from(start), Timestamp.from(end));
        return new Slot(id, start, end);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    void deleteSlot(String doctorId, String slotId) {
        lockDoctor(doctorId);
        require(db.update("DELETE FROM availability_slots WHERE id=? AND doctor_id=?", slotId, doctorId) == 1,
                NOT_FOUND, "Créneau introuvable.");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Appointment.View book(String patient, String idempotency, String doctorId, String slotId) {
        db.update("""
                INSERT INTO booking_requests (patient_id,request_key) VALUES (?,?)
                ON DUPLICATE KEY UPDATE request_key=request_key
                """, patient, idempotency);
        String previous = db.queryForObject("""
                SELECT appointment_id FROM booking_requests WHERE patient_id=? AND request_key=?
                """, String.class, patient, idempotency);
        if (previous != null) {
            Appointment appointment = appointment(previous);
            require(appointment.doctorId.equals(doctorId) && appointment.slotId.equals(slotId),
                    CONFLICT, "Cette clé a déjà servi pour une autre réservation.");
            return view(appointment);
        }

        Doctor doctor = lockDoctor(doctorId);
        require(doctor.listed, CONFLICT, "Ce médecin ne prend pas de nouveaux rendez-vous.");
        Slot slot = db.query("SELECT id,starts_at,ends_at FROM availability_slots WHERE id=? AND doctor_id=?",
                SLOT, slotId, doctorId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Créneau introuvable."));
        require(slot.startsAt().isAfter(Instant.now()), CONFLICT, "Créneau passé.");
        require(appointments.overlapping(doctorId, slot.startsAt(), slot.endsAt()) == 0, CONFLICT,
                "Ce créneau n’est plus disponible.");
        Appointment appointment = appointments.saveAndFlush(new Appointment(doctorId, patient, slot));
        db.update("UPDATE booking_requests SET appointment_id=? WHERE patient_id=? AND request_key=?",
                appointment.id, patient, idempotency);
        event(EventEnvelope.BOOKED, appointment);
        return appointment.view(doctor.name, false);
    }

    @Transactional(readOnly = true)
    List<Appointment.View> list(Jwt jwt, int page) {
        var paging = PageRequest.of(page, 100);
        List<Appointment> items = switch (WebSupport.role(jwt)) {
            case "PATIENT" -> appointments.findByPatientIdOrderByStartsAtDesc(jwt.getSubject(), paging);
            case "DOCTOR" -> appointments.findByDoctorIdOrderByStartsAtDesc(jwt.getSubject(), paging);
            case "ADMIN" -> appointments.findAllByOrderByStartsAtDesc(paging);
            default -> throw new ResponseStatusException(FORBIDDEN);
        };
        return items.stream().map(this::view).toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Appointment.View change(Jwt jwt, String id, Appointment.Status next) {
        // Read the immutable owner without loading a stale JPA entity before taking the lock.
        String owner = db.query("SELECT doctor_id FROM appointments WHERE id=?", (r,n) -> r.getString(1), id)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        Doctor doctor = lockDoctor(owner);
        Appointment a = appointment(id);
        boolean isDoctor = jwt.getSubject().equals(a.doctorId);
        boolean participant = isDoctor || jwt.getSubject().equals(a.patientId);
        require(participant, FORBIDDEN, "Rendez-vous inaccessible.");
        Instant now = Instant.now();
        boolean allowed = switch (next) {
            case CONFIRMED -> isDoctor && a.status == Appointment.Status.PENDING && a.endsAt.isAfter(now);
            case CANCELLED -> (a.status == Appointment.Status.PENDING || a.status == Appointment.Status.CONFIRMED)
                    && a.endsAt.isAfter(now);
            case COMPLETED -> isDoctor && a.status == Appointment.Status.CONFIRMED && !a.startsAt.isAfter(now);
            case NO_SHOW -> isDoctor && a.status == Appointment.Status.CONFIRMED && !a.endsAt.isAfter(now);
            default -> false;
        };
        require(allowed, CONFLICT, "Transition de rendez-vous impossible.");
        a.status = next;
        switch (next) {
            case CONFIRMED -> event(EventEnvelope.CONFIRMED, a);
            case CANCELLED -> event(EventEnvelope.CANCELLED, a);
            case COMPLETED -> event(EventEnvelope.COMPLETED, a);
            default -> { }
        }
        return a.view(doctor.name, video.available(a));
    }

    @Transactional(readOnly = true)
    VideoService.Join join(String id, Jwt jwt) {
        Appointment a = appointment(id);
        require(jwt.getSubject().equals(a.doctorId) || jwt.getSubject().equals(a.patientId),
                FORBIDDEN, "Accès à la salle refusé.");
        return video.join(a, jwt.getSubject());
    }

    boolean hasCare(String doctor, String patient) {
        return appointments.careRelationship(doctor, patient) > 0;
    }

    private void event(String route, Appointment a) {
        outbox.store(route, new AppointmentEvent(a.id, a.patientId, a.doctorId, a.startsAt));
    }

    private Appointment appointment(String id) {
        return appointments.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Rendez-vous introuvable."));
    }

    private Doctor lockDoctor(String doctor) {
        return doctors.lock(doctor).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Profil médecin introuvable."));
    }

    private Appointment.View view(Appointment a) {
        return a.view(db.queryForObject("SELECT name FROM doctors WHERE id=?", String.class, a.doctorId), video.available(a));
    }

    record Profile(String id, String name, String specialtyId, String specialty, String clinic, String city, String bio, boolean listed) {}
    record Specialty(String id, String name) {}
    record Slot(String id, Instant startsAt, Instant endsAt) {}
    record AppointmentEvent(String appointmentId, String patientId, String doctorId, Instant startsAt) {}
}
