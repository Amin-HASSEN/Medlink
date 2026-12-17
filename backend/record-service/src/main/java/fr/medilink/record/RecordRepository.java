package fr.medilink.record;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface RecordRepository extends JpaRepository<MedicalRecord, String> {
    List<MedicalRecord> findByPatientIdAndDeletedAtIsNullOrderByCreatedAtDesc(String patient, Pageable page);
    Optional<MedicalRecord> findByPatientIdAndIdAndDeletedAtIsNull(String patient, String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from MedicalRecord r where r.patientId=:patient and r.id=:id and r.deletedAt is null")
    Optional<MedicalRecord> lock(String patient, String id);
}
