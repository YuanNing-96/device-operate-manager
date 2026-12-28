-- Move the SSH blacklist into a generic per-device capability result configuration.
-- The capability itself will be seeded by BuiltinCapabilitySeeder; the configuration
-- key is capability + version so a future result shape can use a new configuration.

CREATE TABLE device_capability_result_configs (
  id CHAR(36) NOT NULL,
  device_id CHAR(36) NOT NULL,
  capability_key VARCHAR(64) NOT NULL,
  capability_version VARCHAR(64) NOT NULL,
  config JSON NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_device_cap_result_config (device_id, capability_key, capability_version),
  KEY idx_device_cap_result_config_device (device_id),
  CONSTRAINT fk_device_cap_result_config_device FOREIGN KEY (device_id) REFERENCES devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO device_capability_result_configs
  (id, device_id, capability_key, capability_version, config, created_at, updated_at)
SELECT UUID(), id, 'ssh.users.list', '1.0.0',
       JSON_OBJECT('selected', ssh_blocked_users), NOW(6), NOW(6)
FROM devices
WHERE ssh_blocked_users IS NOT NULL AND JSON_LENGTH(ssh_blocked_users) > 0;

ALTER TABLE devices DROP COLUMN ssh_users, DROP COLUMN ssh_blocked_users;
