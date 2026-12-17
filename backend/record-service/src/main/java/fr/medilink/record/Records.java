package fr.medilink.record;

import static fr.medilink.core.WebSupport.require;
import static org.springframework.http.HttpStatus.*;

import fr.medilink.core.WebSupport;
import java.net.http.HttpClient;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Service
class Records {
    private final RecordRepository records;
    private final JdbcTemplate db;
    private final RecordEncryption encryption;
    private final RecordAudit audit;
    private final HospitalAdapter hospital;
    private final RestClient appointments;
    private final TransactionTemplate transaction;

    Records(RecordRepository records, JdbcTemplate db, RecordEncryption encryption, RecordAudit audit,
            HospitalAdapter hospital, PlatformTransactionManager manager,
            @Value("${APPOINTMENT_URL:http://localhost:8082}") String appointmentUrl) {
        this.records = records;
        this.db = db;
        this.encryption = encryption;
        this.audit = audit;
        this.hospital = hospital;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.appointments = RestClient.builder().baseUrl(appointmentUrl).requestFactory(factory).build();
        this.transaction = new TransactionTemplate(manager);
    }

    List<Summary> list(Jwt jwt, RecordAudit.Access actor, String patient, int page) {
        return audited(jwt, actor, patient, null, "LIST", access -> {
            var entries = records.findByPatientIdAndDeletedAtIsNullOrderByCreatedAtDesc(patient, PageRequest.of(page, 50));
            return entries.stream().map(record -> {
                audit.success(actor, patient, record.id, "READ_METADATA");
                return summary(record, encryption.decrypt(record));
            }).toList();
        });
    }

    Detail read(Jwt jwt, RecordAudit.Access actor, String patient, String id) {
        return audited(jwt, actor, patient, id, "READ", access -> detail(records
                .findByPatientIdAndIdAndDeletedAtIsNull(patient, id).orElseThrow(Records::missing)));
    }

    Detail create(Jwt jwt, RecordAudit.Access actor, String patient, RecordController.Input input) {
        String id = UUID.randomUUID().toString();
        return audited(jwt, actor, patient, id, "CREATE", access -> {
            var contents = checked(input);
            canWrite(actor, input.kind());
            require(input.kind() != MedicalRecord.Kind.HOSPITAL_REFERENCE, BAD_REQUEST, "Utilisez l’intégration hospitalière.");
            var saved = records.save(new MedicalRecord(id, patient, actor.id(), input.kind(),
                    encryption.encrypt(id, patient, input.kind(), contents)));
            return detail(saved);
        });
    }

    Detail update(Jwt jwt, RecordAudit.Access actor, String patient, String id, RecordController.Input input) {
        return audited(jwt, actor, patient, id, "UPDATE", access -> {
            MedicalRecord target = records.lock(patient, id).orElseThrow(Records::missing);
            require(target.kind == input.kind() && target.kind != MedicalRecord.Kind.HOSPITAL_REFERENCE,
                    BAD_REQUEST, "Le type de dossier ne peut pas être modifié.");
            canEdit(actor, target);
            var contents = checked(input);
            target.replace(encryption.encrypt(id, patient, input.kind(), contents));
            return detail(target);
        });
    }

    void delete(Jwt jwt, RecordAudit.Access actor, String patient, String id) {
        audited(jwt, actor, patient, id, "DELETE", access -> {
            MedicalRecord target = records.lock(patient, id).orElseThrow(Records::missing);
            canEdit(actor, target);
            target.deletedAt = Instant.now();
            return null;
        });
    }

    Detail hospitalReference(Jwt jwt, RecordAudit.Access actor, String patient) {
        String id = UUID.randomUUID().toString();
        return audited(jwt, actor, patient, id, "SOAP_IMPORT", access -> {
            require(actor.role().equals("DOCTOR"), FORBIDDEN, "Import réservé au médecin autorisé.");
            String reference = hospital.reference(patient);
            var kind = MedicalRecord.Kind.HOSPITAL_REFERENCE;
            var contents = new RecordEncryption.Contents("Référence hospitalière", reference, null, null, null);
            return detail(records.save(new MedicalRecord(id, patient, actor.id(), kind,
                    encryption.encrypt(id, patient, kind, contents))));
        });
    }

    private <T> T audited(Jwt jwt, RecordAudit.Access actor, String patient, String id, String action,
                          Function<RecordAudit.Access, T> operation) {
        try {
            return transaction.execute(status -> {
                authorize(jwt, actor, patient);
                T result = operation.apply(actor);
                audit.success(actor, patient, id, action);
                return result;
            });
        } catch (RuntimeException ex) {
            audit.failure(actor, patient, id, action);
            throw ex;
        }
    }

    private void authorize(Jwt jwt, RecordAudit.Access actor, String patient) {
        if (actor.role().equals("PATIENT") && actor.id().equals(patient)) return;
        require(actor.role().equals("DOCTOR"), FORBIDDEN, "Accès au dossier refusé.");
        var grants = db.query("""
                SELECT active,expires_at FROM consents WHERE patient_id=? AND doctor_id=? FOR SHARE
                """, (r,n) -> r.getBoolean(1) && r.getTimestamp(2).toInstant().isAfter(Instant.now()), patient, actor.id());
        require(grants.contains(true), FORBIDDEN, "Consentement actif requis.");
        Care relationship;
        try {
            relationship = appointments.get().uri("/internal/care/{id}", patient)
                    .headers(headers -> {
                        headers.setBearerAuth(jwt.getTokenValue());
                        headers.set(WebSupport.CORRELATION, WebSupport.correlation());
                    }).retrieve().body(Care.class);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE, "La relation de soins ne peut pas être vérifiée.");
        }
        require(relationship != null && relationship.authorized(), FORBIDDEN, "Relation de soins requise.");
    }

    private void canWrite(RecordAudit.Access actor, MedicalRecord.Kind kind) {
        require(actor.role().equals("DOCTOR") || switch (kind) {
            case PROFILE, HISTORY, ALLERGY, DOCUMENT -> true;
            default -> false;
        }, FORBIDDEN, "Saisie réservée au médecin.");
    }

    private void canEdit(RecordAudit.Access actor, MedicalRecord target) {
        canWrite(actor, target.kind);
        require(target.authorId.equals(actor.id()), FORBIDDEN, "Seul l’auteur peut modifier cette entrée.");
    }

    private RecordEncryption.Contents checked(RecordController.Input input) {
        if (input.kind() == MedicalRecord.Kind.DOCUMENT) {
            require(input.filename() != null && !input.filename().isBlank() && input.base64() != null
                    && !input.base64().isBlank(), BAD_REQUEST, "Fichier obligatoire.");
            try {
                require(Base64.getDecoder().decode(input.base64()).length <= 1_500_000, BAD_REQUEST, "Fichier trop volumineux.");
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(BAD_REQUEST, "Encodage de fichier invalide.");
            }
        } else {
            require(input.text() != null && !input.text().isBlank() && input.base64() == null,
                    BAD_REQUEST, "Saisissez le contenu du dossier.");
        }
        return new RecordEncryption.Contents(input.title().strip(), input.text(), input.filename(),
                input.kind() == MedicalRecord.Kind.DOCUMENT ? "application/octet-stream" : null, input.base64());
    }

    private Detail detail(MedicalRecord record) {
        var contents = encryption.decrypt(record);
        return new Detail(summary(record, contents), contents.text(), contents.filename(), contents.mediaType(), contents.base64());
    }

    private static Summary summary(MedicalRecord record, RecordEncryption.Contents contents) {
        return new Summary(record.id, record.authorId, record.kind, contents.title(), record.createdAt, record.modifiedAt);
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(NOT_FOUND, "Entrée introuvable.");
    }

    record Summary(String id, String authorId, MedicalRecord.Kind kind, String title, Instant createdAt, Instant modifiedAt) {}
    record Detail(Summary entry, String text, String filename, String mediaType, String base64) {}
    record Care(boolean authorized) {}
}
