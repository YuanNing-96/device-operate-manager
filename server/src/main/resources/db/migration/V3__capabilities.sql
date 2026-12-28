-- M3 capability catalog, device groups, and capability policies.
-- Policy rows are tri-state: an absent row is "unset"; present rows are allow or deny.
-- The effective policy is computed on the server; the agent only receives the result.

CREATE TABLE capabilities (
  capability_key VARCHAR(64) NOT NULL,
  name VARCHAR(128) NOT NULL,
  summary VARCHAR(255) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (capability_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE capability_versions (
  id CHAR(36) NOT NULL,
  capability_key VARCHAR(64) NOT NULL,
  version VARCHAR(64) NOT NULL,
  source VARCHAR(16) NOT NULL,
  query_mode VARCHAR(16) NOT NULL DEFAULT 'single',
  mutates_state TINYINT(1) NOT NULL DEFAULT 0,
  requires_sudo TINYINT(1) NOT NULL DEFAULT 0,
  manifest JSON NOT NULL,
  package_sha512 CHAR(128) NULL,
  signature TEXT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'active',
  published_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_capability_versions_key_version (capability_key, version),
  KEY idx_capability_versions_active (capability_key, status, published_at),
  CONSTRAINT fk_capability_versions_capability FOREIGN KEY (capability_key) REFERENCES capabilities (capability_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE device_groups (
  id CHAR(36) NOT NULL,
  name VARCHAR(128) NOT NULL,
  description VARCHAR(255) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_device_groups_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE device_group_members (
  group_id CHAR(36) NOT NULL,
  device_id CHAR(36) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  PRIMARY KEY (group_id, device_id),
  KEY idx_device_group_members_device (device_id),
  CONSTRAINT fk_device_group_members_group FOREIGN KEY (group_id) REFERENCES device_groups (id),
  CONSTRAINT fk_device_group_members_device FOREIGN KEY (device_id) REFERENCES devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE group_capability_policies (
  id CHAR(36) NOT NULL,
  group_id CHAR(36) NOT NULL,
  capability_key VARCHAR(64) NOT NULL,
  effect VARCHAR(8) NOT NULL,
  parameter_policy JSON NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_group_capability_policy (group_id, capability_key),
  KEY idx_group_capability_key (capability_key),
  CONSTRAINT fk_group_capability_group FOREIGN KEY (group_id) REFERENCES device_groups (id),
  CONSTRAINT fk_group_capability_capability FOREIGN KEY (capability_key) REFERENCES capabilities (capability_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE device_capability_policies (
  id CHAR(36) NOT NULL,
  device_id CHAR(36) NOT NULL,
  capability_key VARCHAR(64) NOT NULL,
  effect VARCHAR(8) NOT NULL,
  parameter_policy JSON NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_device_capability_policy (device_id, capability_key),
  KEY idx_device_capability_key (capability_key),
  CONSTRAINT fk_device_capability_device FOREIGN KEY (device_id) REFERENCES devices (id),
  CONSTRAINT fk_device_capability_capability FOREIGN KEY (capability_key) REFERENCES capabilities (capability_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
