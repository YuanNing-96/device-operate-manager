package dev.dom.server.device;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dom.server.auth.Tokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class DeviceSshPolicyTests {

	@Autowired
	private DeviceService deviceService;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void reportsLoginUsersAndSubtractsServerBlacklist() {
		UUID deviceId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO devices(id, name, platform, ssh_port, status, device_token_hash,
				created_at, updated_at)
			VALUES (?, ?, 'linux', 22, 'offline', ?, ?, ?)
			""", deviceId.toString(), "ssh-policy-test", Tokens.sha256Hex("ssh-policy-" + deviceId),
			Timestamp.from(now), Timestamp.from(now));

		JsonArray sshUsers = JsonParser.parseString("""
			[
			  {"username":"root","uid":0,"home":"/root","shell":"/bin/bash","allowed":true},
			  {"username":"alarm","uid":1000,"home":"/home/alarm","shell":"/bin/bash","allowed":false},
			  {"username":"dsh","uid":1001,"home":"/home/dsh","shell":"/bin/bash","allowed":true}
			]
			""").getAsJsonArray();
		JsonObject metrics = new JsonObject();
		metrics.addProperty("cpu_percent", 1.0);
		deviceService.recordHeartbeat(deviceId, metrics, sshUsers, "127.0.0.1");

		DeviceService.DeviceView reported = deviceService.getDevice(deviceId);
		assertEquals(List.of("root", "dsh"), reported.sshAllowedUsers());
		assertEquals(3, reported.sshUsers().size());
		assertTrue(reported.sshUsers().get(0).allowed());
		assertFalse(reported.sshUsers().get(1).allowed());

		DeviceService.DeviceView blocked = deviceService.updateSshBlockedUsers(deviceId,
			List.of("root"), UUID.randomUUID());
		assertEquals(List.of("root"), blocked.sshBlockedUsers());
		assertEquals(List.of("dsh"), blocked.sshAllowedUsers());
		assertTrue(deviceService.isSshUserBlocked(deviceId, "root"));
		assertFalse(deviceService.isSshUserBlocked(deviceId, "dsh"));

		DeviceService.DshDeviceView dshView = deviceService.listDshDevices().stream()
			.filter(item -> item.id().equals(deviceId))
			.findFirst()
			.orElseThrow();
		assertEquals(List.of("dsh"), dshView.sshAllowedUsers());
	}
}
