package fr.medilink.record;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "medical_records")
class MedicalRecord {
    @Id String id;
    String patientId;
    String authorId;
    @Enumerated(EnumType.STRING)
    Kind kind;
    String keyId;
    @Column(columnDefinition = "MEDIUMBLOB")
    byte[] ciphertext;
    Instant createdAt;
    Instant modifiedAt;
    Instant deletedAt;

    protected MedicalRecord() {}

    MedicalRecord(String id, String patient, String author, Kind kind, RecordEncryption.Encrypted contents) {
        this.id = id;
        this.patientId = patient;
        this.authorId = author;
        this.kind = kind;
        this.createdAt = Instant.now();
        replace(contents);
    }

    void replace(RecordEncryption.Encrypted contents) {
        keyId = contents.keyId();
        ciphertext = contents.ciphertext();
        modifiedAt = Instant.now();
    }

    enum Kind { PROFILE, HISTORY, DIAGNOSIS, ALLERGY, PRESCRIPTION, CONSULTATION_REPORT, DOCUMENT, HOSPITAL_REFERENCE }
}
