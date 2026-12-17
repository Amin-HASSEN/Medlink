package fr.medilink.appointment;

import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface AppointmentRepository extends JpaRepository<Appointment, String> {
    @Query("""
            select count(a) from Appointment a where a.doctorId=:doctor and a.status <> 'CANCELLED'
            and a.startsAt < :end and a.endsAt > :start
            """)
    long overlapping(String doctor, Instant start, Instant end);

    List<Appointment> findByPatientIdOrderByStartsAtDesc(String id, Pageable page);
    List<Appointment> findByDoctorIdOrderByStartsAtDesc(String id, Pageable page);
    List<Appointment> findAllByOrderByStartsAtDesc(Pageable page);

    @Query("""
            select count(a) from Appointment a where a.doctorId=:doctor and a.patientId=:patient
            and a.status in ('CONFIRMED', 'COMPLETED')
            """)
    long careRelationship(String doctor, String patient);
}
