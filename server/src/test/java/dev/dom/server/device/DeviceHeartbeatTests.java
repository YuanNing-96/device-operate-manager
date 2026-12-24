package dev.dom.server.device;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import dev.dom.server.auth.Tokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class DeviceHeartbeatTests {

	@Autowired
	private DeviceService deviceService;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void heartbeatUpdatesAgentVersionAndIgnoresInvalidVersion() {
		UUID deviceId = UUID.randomUUID();
		String suffix = deviceId.toString().replace("-", "").substring(0, 8);
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO devices(id, name, platform, ssh_port, status, agent_version,
				device_token_hash, created_at, updated_at)
			VALUES (?, ?, 'linux', 22, 'online', '0.1.0', ?, ?, ?)
			""", deviceId.toString(), "heartbeat-device-" + suffix,
			Tokens.sha256Hex("heartbeat-" + suffix), Timestamp.from(now), Timestamp.from(now));

		deviceService.recordHeartbeat(deviceId, null, "0.3.2", "127.0.0.1");
		assertEquals("0.3.2", agentVersion(deviceId));

		deviceService.recordHeartbeat(deviceId, null, "not a version", "127.0.0.1");
		assertEquals("0.3.2", agentVersion(deviceId));

		deviceService.recordHeartbeat(deviceId, null, null, "127.0.0.1");
		assertEquals("0.3.2", agentVersion(deviceId));
	}

	private String agentVersion(UUID deviceId) {
		return jdbc.queryForObject("SELECT agent_version FROM devices WHERE id = ?",
			String.class, deviceId.toString());
	}
}
