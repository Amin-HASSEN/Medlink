CREATE TABLE specialties (
  id VARCHAR(36) PRIMARY KEY,
  name VARCHAR(100) NOT NULL UNIQUE
);
INSERT INTO specialties VALUES
 ('a37d039c-80b4-4bee-9426-c60b801951f0','Médecine générale'),
 ('c33b364b-325d-4dc3-800a-d8a8a1732de8','Dermatologie'),
 ('f070d46f-7f7a-4816-b2de-b70ebad2d525','Cardiologie'),
 ('31b5e5c6-25fd-48f8-a0e5-79d652658926','Pédiatrie'),
 ('4e990249-1144-4537-86e8-025600a80e57','Psychologie'),
 ('b65a28df-a90a-4c72-aaa6-845230a27779','Nutrition');
CREATE TABLE doctors (
  id VARCHAR(36) PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  specialty_id VARCHAR(36) NOT NULL,
  clinic VARCHAR(120) NOT NULL,
  city VARCHAR(100) NOT NULL,
  bio VARCHAR(1000) NOT NULL,
  listed BOOLEAN NOT NULL,
  INDEX ix_doctor_specialty (specialty_id, listed),
  FOREIGN KEY (specialty_id) REFERENCES specialties(id)
);
CREATE TABLE availability_slots (
  id VARCHAR(36) PRIMARY KEY,
  doctor_id VARCHAR(36) NOT NULL,
  starts_at TIMESTAMP(6) NOT NULL,
  ends_at TIMESTAMP(6) NOT NULL,
  CHECK (ends_at > starts_at),
  UNIQUE KEY uq_slot (doctor_id, starts_at),
  FOREIGN KEY (doctor_id) REFERENCES doctors(id)
);
CREATE TABLE appointments (
  id VARCHAR(36) PRIMARY KEY,
  slot_id VARCHAR(36) NOT NULL,
  doctor_id VARCHAR(36) NOT NULL,
  patient_id VARCHAR(36) NOT NULL,
  starts_at TIMESTAMP(6) NOT NULL,
  ends_at TIMESTAMP(6) NOT NULL,
  status VARCHAR(12) NOT NULL CHECK (status IN ('PENDING','CONFIRMED','CANCELLED','COMPLETED','NO_SHOW')),
  active_slot VARCHAR(36) GENERATED ALWAYS AS (CASE WHEN status <> 'CANCELLED' THEN slot_id ELSE NULL END) STORED,
  created_at TIMESTAMP(6) NOT NULL,
  CHECK (ends_at > starts_at),
  UNIQUE KEY uq_active_slot (active_slot),
  INDEX ix_appointments_doctor (doctor_id, starts_at, ends_at),
  INDEX ix_appointments_patient (patient_id, starts_at),
  INDEX ix_care (doctor_id, patient_id, status),
  FOREIGN KEY (doctor_id) REFERENCES doctors(id),
  FOREIGN KEY (slot_id) REFERENCES availability_slots(id)
);
CREATE TABLE booking_requests (
  patient_id VARCHAR(36) NOT NULL,
  request_key VARCHAR(36) NOT NULL,
  appointment_id VARCHAR(36),
  PRIMARY KEY (patient_id, request_key),
  FOREIGN KEY (appointment_id) REFERENCES appointments(id)
);
CREATE TABLE event_outbox (
  id VARCHAR(36) PRIMARY KEY,
  routing_key VARCHAR(64) NOT NULL,
  body BLOB NOT NULL,
  next_attempt TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  attempts INTEGER NOT NULL DEFAULT 0,
  INDEX ix_outbox_next (next_attempt,id)
);
