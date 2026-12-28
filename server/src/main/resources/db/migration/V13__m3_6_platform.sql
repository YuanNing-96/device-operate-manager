-- M3.6: soft-deleted capabilities, richer device telemetry, metric rollups,
-- and signed agent update packages.

ALTER TABLE capabilities
  ADD COLUMN deleted_at DATETIME(6) NULL AFTER summary,
  ADD KEY idx_capabilities_deleted (deleted_at);

ALTER TABLE devices
  ADD COLUMN sandbox_supported TINYINT(1) NULL AFTER agent_version,
  ADD COLUMN sandbox_checked_at DATETIME(6) NULL AFTER sandbox_supported,
  ADD COLUMN agent_update_status VARCHAR(24) NULL AFTER sandbox_checked_at,
  ADD COLUMN agent_update_version VARCHAR(64) NULL AFTER agent_update_status,
  ADD COLUMN agent_update_error VARCHAR(512) NULL AFTER agent_update_version,
  ADD COLUMN agent_update_reported_at DATETIME(6) NULL AFTER agent_update_error;

ALTER TABLE device_metrics
  ADD COLUMN cpu_per_core JSON NULL AFTER cpu_percent,
  ADD COLUMN memory JSON NULL AFTER mem_percent,
  ADD COLUMN disks JSON NULL AFTER disk_percent,
  ADD COLUMN power JSON NULL AFTER services,
  ADD COLUMN warnings JSON NULL AFTER power;

CREATE TABLE device_metric_rollups (
  id BIGINT NOT NULL AUTO_INCREMENT,
  device_id CHAR(36) NOT NULL,
  bucket_kind VARCHAR(8) NOT NULL,
  bucket_start DATETIME(6) NOT NULL,
  cpu_avg DOUBLE NULL,
  cpu_max DOUBLE NULL,
  mem_avg DOUBLE NULL,
  mem_max DOUBLE NULL,
  disk_avg DOUBLE NULL,
  disk_max DOUBLE NULL,
  samples INT NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_device_metric_rollup (device_id, bucket_kind, bucket_start),
  KEY idx_device_metric_rollup_time (device_id, bucket_kind, bucket_start),
  CONSTRAINT fk_device_metric_rollup_device FOREIGN KEY (device_id) REFERENCES devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE agent_update_packages (
  id CHAR(36) NOT NULL,
  version VARCHAR(64) NOT NULL,
  filename VARCHAR(255) NOT NULL,
  size_bytes BIGINT NOT NULL,
  sha512 CHAR(128) NOT NULL,
  signature TEXT NOT NULL,
  signing_key_id VARCHAR(64) NOT NULL,
  notes VARCHAR(512) NULL,
  content LONGBLOB NOT NULL,
  uploaded_by CHAR(36) NULL,
  created_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_agent_update_package_version (version),
  CONSTRAINT fk_agent_update_package_uploader FOREIGN KEY (uploaded_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE agent_update_deliveries (
  id CHAR(36) NOT NULL,
  device_id CHAR(36) NOT NULL,
  current_version VARCHAR(64) NOT NULL,
  target_version VARCHAR(64) NOT NULL,
  status VARCHAR(24) NOT NULL,
  error_text VARCHAR(1024) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_agent_update_delivery (device_id, current_version, target_version),
  KEY idx_agent_update_delivery_status (status, updated_at),
  CONSTRAINT fk_agent_update_delivery_device FOREIGN KEY (device_id) REFERENCES devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
