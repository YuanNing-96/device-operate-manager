-- Generic resources produced by capability operations (for example an
-- authorized_keys entry). The server owns expiry, revocation, and cleanup;
-- cleanup still runs through a signed capability operation on the device.

CREATE TABLE capability_resources (
  id CHAR(36) NOT NULL,
  resource_type VARCHAR(64) NOT NULL,
  resource_key VARCHAR(128) NOT NULL,
  device_id CHAR(36) NOT NULL,
  capability_key VARCHAR(64) NOT NULL,
  capability_version VARCHAR(64) NOT NULL,
  owner_type VARCHAR(16) NOT NULL,
  owner_id VARCHAR(64) NULL,
  params JSON NOT NULL,
  status VARCHAR(24) NOT NULL,
  expires_at DATETIME(6) NULL,
  origin_operation_id CHAR(36) NULL,
  cleanup_capability_key VARCHAR(64) NOT NULL,
  cleanup_capability_version VARCHAR(64) NOT NULL,
  cleanup_params JSON NOT NULL,
  cleanup_attempts INT NOT NULL DEFAULT 0,
  next_cleanup_at DATETIME(6) NULL,
  revoke_reason VARCHAR(32) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  cleaned_at DATETIME(6) NULL,
  revoked_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_capability_resources_key (resource_type, resource_key, device_id),
  UNIQUE KEY uk_capability_resources_origin (origin_operation_id),
  KEY idx_capability_resources_status_expiry (status, expires_at, next_cleanup_at),
  KEY idx_capability_resources_device (device_id),
  KEY idx_capability_resources_owner (owner_type, owner_id),
  CONSTRAINT fk_capability_resources_device FOREIGN KEY (device_id) REFERENCES devices (id),
  CONSTRAINT fk_capability_resources_capability FOREIGN KEY (capability_key)
    REFERENCES capabilities (capability_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE capability_operations
  ADD COLUMN resource_id CHAR(36) NULL AFTER consent_id,
  ADD KEY idx_capability_operations_resource (resource_id);
