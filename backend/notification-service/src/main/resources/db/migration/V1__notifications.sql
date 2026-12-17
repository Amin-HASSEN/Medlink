CREATE TABLE processed_events (
  event_id VARCHAR(36) PRIMARY KEY,
  event_type VARCHAR(40) NOT NULL,
  processed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);
CREATE TABLE notifications (
  id VARCHAR(36) PRIMARY KEY,
  recipient_id VARCHAR(36) NOT NULL,
  appointment_id VARCHAR(36) NOT NULL,
  kind VARCHAR(32) NOT NULL,
  event_id VARCHAR(36),
  starts_at TIMESTAMP(6) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  read_at TIMESTAMP(6),
  UNIQUE KEY uq_notification_delivery (event_id,recipient_id),
  INDEX ix_notification_recipient (recipient_id,created_at)
);
CREATE TABLE reminders (
  appointment_id VARCHAR(36) NOT NULL,
  recipient_id VARCHAR(36) NOT NULL,
  starts_at TIMESTAMP(6) NOT NULL,
  due_at TIMESTAMP(6) NOT NULL,
  finished BOOLEAN NOT NULL,
  PRIMARY KEY (appointment_id,recipient_id),
  INDEX ix_due_reminders (finished,due_at)
);
