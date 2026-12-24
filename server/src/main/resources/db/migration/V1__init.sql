-- DOM initial schema. All timestamps are stored in UTC.

CREATE TABLE users (
  id CHAR(36) NOT NULL,
  username VARCHAR(64) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  totp_secret VARCHAR(255) NULL,
  totp_enabled TINYINT(1) NOT NULL DEFAULT 0,
  status VARCHAR(16) NOT NULL DEFAULT 'active',
  created_at DATETIME(6) NOT NULL,
  last_login_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE client_sessions (
  id CHAR(36) NOT NULL,
  user_id CHAR(36) NOT NULL,
  token_hash CHAR(64) NOT NULL,
  client_type VARCHAR(16) NOT NULL,
  device_fingerprint VARCHAR(255) NULL,
  device_info JSON NULL,
  ip VARCHAR(64) NULL,
  login_at DATETIME(6) NOT NULL,
  last_seen_at DATETIME(6) NULL,
  expires_at DATETIME(6) NOT NULL,
  revoked_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_client_sessions_token (token_hash),
  KEY idx_client_sessions_user (user_id),
  KEY idx_client_sessions_expiry (expires_at),
  CONSTRAINT fk_client_sessions_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE refresh_tokens (
  id CHAR(36) NOT NULL,
  user_id CHAR(36) NOT NULL,
  token_hash CHAR(64) NOT NULL,
  client_type VARCHAR(16) NOT NULL,
  device_fingerprint VARCHAR(255) NULL,
  created_at DATETIME(6) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  revoked_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_refresh_tokens_token (token_hash),
  KEY idx_refresh_tokens_user (user_id),
  CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE login_history (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id CHAR(36) NULL,
  username VARCHAR(64) NULL,
  client_type VARCHAR(16) NULL,
  device_fingerprint VARCHAR(255) NULL,
  device_info JSON NULL,
  ip VARCHAR(64) NULL,
  result VARCHAR(16) NOT NULL,
  reason VARCHAR(255) NULL,
  occurred_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_login_history_time (occurred_at),
  KEY idx_login_history_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE devices (
  id CHAR(36) NOT NULL,
  name VARCHAR(128) NOT NULL,
  platform VARCHAR(32) NULL,
  os_info JSON NULL,
  hostname VARCHAR(255) NULL,
  ssh_host VARCHAR(255) NULL,
  ssh_port INT NOT NULL DEFAULT 22,
  ssh_user VARCHAR(64) NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'offline',
  last_heartbeat_at DATETIME(6) NULL,
  last_ip VARCHAR(64) NULL,
  agent_version VARCHAR(32) NULL,
  device_token_hash CHAR(64) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_devices_token (device_token_hash),
  KEY idx_devices_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE device_metrics (
  id BIGINT NOT NULL AUTO_INCREMENT,
  device_id CHAR(36) NOT NULL,
  collected_at DATETIME(6) NOT NULL,
  cpu_percent DOUBLE NULL,
  mem_percent DOUBLE NULL,
  disk_percent DOUBLE NULL,
  uptime_seconds BIGINT NULL,
  gpu JSON NULL,
  hardware JSON NULL,
  software JSON NULL,
  services JSON NULL,
  PRIMARY KEY (id),
  KEY idx_device_metrics_device_time (device_id, collected_at),
  CONSTRAINT fk_device_metrics_device FOREIGN KEY (device_id) REFERENCES devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE pairing_tokens (
  id CHAR(36) NOT NULL,
  token_hash CHAR(64) NOT NULL,
  label VARCHAR(128) NULL,
  expires_at DATETIME(6) NOT NULL,
  used_at DATETIME(6) NULL,
  created_by CHAR(36) NULL,
  created_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_pairing_tokens_token (token_hash),
  KEY idx_pairing_tokens_expiry (expires_at),
  CONSTRAINT fk_pairing_tokens_creator FOREIGN KEY (created_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE machine_identities (
  id CHAR(36) NOT NULL,
  name VARCHAR(128) NOT NULL,
  token_hash CHAR(64) NOT NULL,
  token_prefix VARCHAR(16) NOT NULL,
  scopes JSON NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'active',
  created_by CHAR(36) NULL,
  created_at DATETIME(6) NOT NULL,
  last_used_at DATETIME(6) NULL,
  revoked_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_machine_identities_token (token_hash),
  CONSTRAINT fk_machine_identities_creator FOREIGN KEY (created_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE access_requests (
  id CHAR(36) NOT NULL,
  requester_type VARCHAR(16) NOT NULL,
  requester_id VARCHAR(64) NOT NULL,
  device_id CHAR(36) NOT NULL,
  purpose VARCHAR(255) NULL,
  ttl_seconds INT NOT NULL,
  public_key TEXT NOT NULL,
  fingerprint VARCHAR(128) NOT NULL,
  status VARCHAR(24) NOT NULL,
  request_expires_at DATETIME(6) NOT NULL,
  decided_by CHAR(36) NULL,
  decided_at DATETIME(6) NULL,
  decision_note VARCHAR(255) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_access_requests_status (status),
  KEY idx_access_requests_device (device_id),
  KEY idx_access_requests_requester (requester_id),
  KEY idx_access_requests_expiry (request_expires_at),
  CONSTRAINT fk_access_requests_device FOREIGN KEY (device_id) REFERENCES devices (id),
  CONSTRAINT fk_access_requests_decyded_by FOREIGN KEY (decided_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE ssh_keys (
  id CHAR(36) NOT NULL,
  request_id CHAR(36) NOT NULL,
  device_id CHAR(36) NOT NULL,
  public_key TEXT NOT NULL,
  fingerprint VARCHAR(128) NOT NULL,
  status VARCHAR(24) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  installed_at DATETIME(6) NULL,
  revoked_at DATETIME(6) NULL,
  revoke_reason VARCHAR(64) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ssh_keys_request (request_id),
  KEY idx_ssh_keys_device (device_id),
  KEY idx_ssh_keys_status_expiry (status, expires_at),
  CONSTRAINT fk_ssh_keys_request FOREIGN KEY (request_id) REFERENCES access_requests (id),
  CONSTRAINT fk_ssh_keys_device FOREIGN KEY (device_id) REFERENCES devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE operations (
  id CHAR(36) NOT NULL,
  device_id CHAR(36) NOT NULL,
  kind VARCHAR(32) NOT NULL,
  request_id CHAR(36) NULL,
  key_id CHAR(36) NULL,
  params JSON NOT NULL,
  status VARCHAR(16) NOT NULL,
  result JSON NULL,
  inverse_log JSON NULL,
  error_text TEXT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  finished_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  KEY idx_operations_device_status (device_id, status),
  KEY idx_operations_key (key_id),
  KEY idx_operations_request (request_id),
  CONSTRAINT fk_operations_device FOREIGN KEY (device_id) REFERENCES devices (id),
  CONSTRAINT fk_operations_request FOREIGN KEY (request_id) REFERENCES access_requests (id),
  CONSTRAINT fk_operations_key FOREIGN KEY (key_id) REFERENCES ssh_keys (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE audit_logs (
  id BIGINT NOT NULL AUTO_INCREMENT,
  actor_type VARCHAR(16) NOT NULL,
  actor_id VARCHAR(64) NULL,
  action VARCHAR(64) NOT NULL,
  target_type VARCHAR(32) NULL,
  target_id VARCHAR(64) NULL,
  details JSON NULL,
  ip VARCHAR(64) NULL,
  occurred_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_audit_logs_time (occurred_at),
  KEY idx_audit_logs_actor (actor_type, actor_id),
  KEY idx_audit_logs_target (target_type, target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE resource_sessions (
  id CHAR(36) NOT NULL,
  type VARCHAR(32) NOT NULL,
  source_device_id CHAR(36) NULL,
  target_device_id CHAR(36) NULL,
  status VARCHAR(16) NOT NULL,
  approved_by CHAR(36) NULL,
  started_at DATETIME(6) NULL,
  ended_at DATETIME(6) NULL,
  config JSON NULL,
  PRIMARY KEY (id),
  KEY idx_resource_sessions_status (status),
  CONSTRAINT fk_resource_sessions_source FOREIGN KEY (source_device_id) REFERENCES devices (id),
  CONSTRAINT fk_resource_sessions_target FOREIGN KEY (target_device_id) REFERENCES devices (id),
  CONSTRAINT fk_resource_sessions_approved_by FOREIGN KEY (approved_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE settings (
  name VARCHAR(64) NOT NULL,
  value_json JSON NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
