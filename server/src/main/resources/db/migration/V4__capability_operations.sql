-- M3 generic capability operation tickets and reusable approval consents.
-- Consents are intentionally narrow: subject + device + capability + version + exact params.
-- A capability denial is evaluated before this layer and cannot be bypassed by a consent.

CREATE TABLE capability_consents (
  id CHAR(36) NOT NULL,
  subject_type VARCHAR(16) NOT NULL,
  subject_id VARCHAR(64) NOT NULL,
  device_id CHAR(36) NOT NULL,
  capability_key VARCHAR(64) NOT NULL,
  capability_version VARCHAR(64) NOT NULL,
  params JSON NOT NULL,
  params_hash CHAR(64) NOT NULL,
  mode VARCHAR(16) NOT NULL,
  expires_at DATETIME(6) NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'active',
  created_by CHAR(36) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  revoked_by CHAR(36) NULL,
  revoked_at DATETIME(6) NULL,
  note VARCHAR(255) NULL,
  PRIMARY KEY (id),
  KEY idx_capability_consents_match (subject_type, subject_id, device_id, capability_key,
    capability_version, params_hash, status, expires_at),
  KEY idx_capability_consents_expiry (status, expires_at),
  CONSTRAINT fk_capability_consents_device FOREIGN KEY (device_id) REFERENCES devices (id),
  CONSTRAINT fk_capability_consents_capability FOREIGN KEY (capability_key) REFERENCES capabilities (capability_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE capability_operations (
  id CHAR(36) NOT NULL,
  requester_type VARCHAR(16) NOT NULL,
  requester_id VARCHAR(64) NOT NULL,
  device_id CHAR(36) NOT NULL,
  capability_key VARCHAR(64) NOT NULL,
  capability_version VARCHAR(64) NOT NULL,
  params JSON NOT NULL,
  params_hash CHAR(64) NOT NULL,
  purpose VARCHAR(255) NULL,
  status VARCHAR(24) NOT NULL,
  approval_mode VARCHAR(16) NULL,
  consent_id CHAR(36) NULL,
  decided_by CHAR(36) NULL,
  decided_at DATETIME(6) NULL,
  decision_note VARCHAR(255) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_capability_operations_status (status, created_at),
  KEY idx_capability_operations_device (device_id, created_at),
  KEY idx_capability_operations_requester (requester_type, requester_id, created_at),
  CONSTRAINT fk_capability_operations_device FOREIGN KEY (device_id) REFERENCES devices (id),
  CONSTRAINT fk_capability_operations_capability FOREIGN KEY (capability_key) REFERENCES capabilities (capability_key),
  CONSTRAINT fk_capability_operations_consent FOREIGN KEY (consent_id) REFERENCES capability_consents (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
