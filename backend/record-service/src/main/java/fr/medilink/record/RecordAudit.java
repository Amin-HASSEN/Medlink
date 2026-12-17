package fr.medilink.record;

import fr.medilink.core.EventEnvelope;
import fr.medilink.core.Outbox;
import fr.medilink.core.WebSupport;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class RecordAudit {
    private final JdbcTemplate db;
    private final Outbox outbox;

    RecordAudit(JdbcTemplate db, Outbox outbox) {
        this.db = db;
        this.outbox = outbox;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void success(Access access, String patient, String record, String action) {
        append(access, patient, record, action, true);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failure(Access access, String patient, String record, String action) {
        append(access, patient, record, action, false);
    }

    private void append(Access actor, String patient, String record, String action, boolean success) {
        var id = UUID.randomUUID();
        db.update("""
                INSERT INTO record_audit (id,actor_id,actor_role,patient_id,record_id,action,occurred_at,
                    purpose,client_ip,correlation_id,succeeded) VALUES (?,?,?,?,?,?,CURRENT_TIMESTAMP(6),?,?,?,?)
                """, id.toString(), actor.id(), actor.role(), patient, record, action, actor.purpose(), actor.ip(),
                WebSupport.correlation(), success);
        outbox.store(EventEnvelope.RECORD_ACCESSED, new AuditEvent(id, action, success));
    }

    List<View> list(int page) {
        return db.query("""
                SELECT * FROM record_audit ORDER BY occurred_at DESC,id LIMIT 100 OFFSET ?
                """, (r,n) -> new View(r.getString("id"), r.getString("actor_id"), r.getString("actor_role"),
                r.getString("patient_id"), r.getString("record_id"), r.getString("action"),
                r.getTimestamp("occurred_at").toInstant(), r.getString("purpose"), r.getString("client_ip"),
                r.getString("correlation_id"), r.getBoolean("succeeded")), page * 100);
    }

    record Access(String id, String role, String ip, String purpose) {}
    record AuditEvent(UUID auditId, String action, boolean succeeded) {}
    record View(String id, String actorId, String actorRole, String patientId, String recordId, String action,
                Instant occurredAt, String purpose, String clientIp, String correlationId, boolean succeeded) {}
}
