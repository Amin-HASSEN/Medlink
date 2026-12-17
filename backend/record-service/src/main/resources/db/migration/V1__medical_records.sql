CREATE TABLE IF NOT EXISTS consents (
  patient_id VARCHAR(36) NOT NULL,
  doctor_id VARCHAR(36) NOT NULL,
  expires_at TIMESTAMP(6) NOT NULL,
  active BOOLEAN NOT NULL,
  changed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (patient_id,doctor_id)
);
CREATE TABLE IF NOT EXISTS medical_records (
  id VARCHAR(36) PRIMARY KEY,
  patient_id VARCHAR(36) NOT NULL,
  author_id VARCHAR(36) NOT NULL,
  kind VARCHAR(32) NOT NULL,
  key_id VARCHAR(32) NOT NULL,
  ciphertext MEDIUMBLOB NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  modified_at TIMESTAMP(6) NOT NULL,
  deleted_at TIMESTAMP(6),
  INDEX ix_records_patient (patient_id,deleted_at,created_at)
);
CREATE TABLE IF NOT EXISTS record_audit (
  id VARCHAR(36) PRIMARY KEY,
  actor_id VARCHAR(36) NOT NULL,
  actor_role VARCHAR(16) NOT NULL,
  patient_id VARCHAR(36) NOT NULL,
  record_id VARCHAR(36),
  action VARCHAR(24) NOT NULL,
  occurred_at TIMESTAMP(6) NOT NULL,
  purpose VARCHAR(24) NOT NULL,
  client_ip VARCHAR(45) NOT NULL,
  correlation_id VARCHAR(64) NOT NULL,
  succeeded BOOLEAN NOT NULL,
  INDEX ix_audit_time (occurred_at,id),
  INDEX ix_audit_patient (patient_id,occurred_at)
);
CREATE TRIGGER IF NOT EXISTS reject_audit_update BEFORE UPDATE ON record_audit FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Audit rows are append-only';
CREATE TRIGGER IF NOT EXISTS reject_audit_delete BEFORE DELETE ON record_audit FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Audit rows are append-only';
CREATE TABLE IF NOT EXISTS event_outbox (
  id VARCHAR(36) PRIMARY KEY,
  routing_key VARCHAR(64) NOT NULL,
  body BLOB NOT NULL,
  next_attempt TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  attempts INTEGER NOT NULL DEFAULT 0,
  INDEX ix_outbox_next (next_attempt,id)
);
