-- M3 package file storage and signed operation permits.

CREATE TABLE capability_package_files (
  capability_version_id CHAR(36) NOT NULL,
  path VARCHAR(255) NOT NULL,
  sha512 CHAR(128) NOT NULL,
  size_bytes BIGINT NOT NULL,
  executable TINYINT(1) NOT NULL DEFAULT 0,
  content LONGBLOB NOT NULL,
  created_at DATETIME(6) NOT NULL,
  PRIMARY KEY (capability_version_id, path),
  CONSTRAINT fk_capability_package_files_version FOREIGN KEY (capability_version_id)
    REFERENCES capability_versions (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE capability_versions
  ADD COLUMN signing_key_id VARCHAR(64) NULL AFTER signature;

CREATE TABLE capability_operation_permits (
  id CHAR(36) NOT NULL,
  operation_id CHAR(36) NOT NULL,
  device_id CHAR(36) NOT NULL,
  capability_key VARCHAR(64) NOT NULL,
  capability_version VARCHAR(64) NOT NULL,
  params_sha512 CHAR(128) NOT NULL,
  payload TEXT NOT NULL,
  signature TEXT NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  used_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_capability_operation_permits_operation (operation_id, created_at),
  KEY idx_capability_operation_permits_expiry (expires_at),
  CONSTRAINT fk_capability_operation_permits_operation FOREIGN KEY (operation_id)
    REFERENCES capability_operations (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
