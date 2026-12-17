CREATE TABLE accounts (
  id VARCHAR(36) PRIMARY KEY,
  email VARCHAR(254) NOT NULL UNIQUE,
  display_name VARCHAR(100) NOT NULL,
  password_hash VARCHAR(60) NOT NULL,
  role VARCHAR(16) NOT NULL CHECK (role IN ('PATIENT','DOCTOR','ADMIN')),
  status VARCHAR(24) NOT NULL CHECK (status IN ('PENDING_EMAIL','PENDING_APPROVAL','ACTIVE','DISABLED','REJECTED')),
  professional_number VARCHAR(60) UNIQUE,
  created_at TIMESTAMP(6) NOT NULL
);
CREATE TABLE action_tokens (
  token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  account_id VARCHAR(36) NOT NULL,
  purpose VARCHAR(20) NOT NULL,
  expires_at TIMESTAMP(6) NOT NULL,
  UNIQUE (account_id,purpose),
  FOREIGN KEY (account_id) REFERENCES accounts(id)
);
CREATE TABLE refresh_tokens (
  token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  account_id VARCHAR(36) NOT NULL,
  family VARCHAR(36) NOT NULL,
  expires_at TIMESTAMP(6) NOT NULL,
  consumed BOOLEAN NOT NULL DEFAULT FALSE,
  revoked BOOLEAN NOT NULL DEFAULT FALSE,
  INDEX ix_refresh_family (family),
  INDEX ix_refresh_expiry (expires_at),
  FOREIGN KEY (account_id) REFERENCES accounts(id)
);
