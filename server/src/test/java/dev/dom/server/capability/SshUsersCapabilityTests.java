package dev.dom.server.capability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.auth.Tokens;
import dev.dom.server.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class SshUsersCapabilityTests {

	@Autowired
	private CapabilityService capabilityService;

	@Autowired
	private CapabilityOperationService operationService;

	@Autowired
	private CapabilityResultConfigService resultConfigService;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void resultConfigFiltersLocalAllowedUsersAndDshSeesProcessedResult() {
		UUID deviceId = insertDevice("config-test");
		AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null,
			"human");
		AuthPrincipal dsh = new AuthPrincipal(AuthPrincipal.Kind.DSH, UUID.randomUUID(), null, "dsh");
		Instant now = Instant.now();
		UUID operationId = UUID.randomUUID();
		jdbc.update("""
			INSERT INTO capability_operations(id, requester_type, requester_id, device_id,
				capability_key, capability_version, params, params_hash, purpose, status,
				result, finished_at, created_at, updated_at)
			VALUES (?, 'dsh', ?, ?, 'ssh.users.list', '1.0.0', '{}', ?, 'test', 'succeeded',
				?, ?, ?, ?)
			""", operationId.toString(), dsh.id().toString(), deviceId.toString(),
			"0".repeat(64), rawResult(), Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> beforeConfig = (List<Map<String, Object>>) operationService
			.getDshOperation(operationId, dsh).result().get("users");
		assertEquals(List.of("root", "dsh"),
			beforeConfig.stream().map(user -> user.get("username")).toList());

		Map<String, Object> saved = resultConfigService.saveConfig(deviceId, "ssh.users.list",
			"1.0.0", Map.of("selected", List.of("root")), human);
		assertEquals(List.of("root"), saved.get("selected"));
		assertTrue(resultConfigService.isSshUserBlocked(deviceId, "root"));
		assertFalse(resultConfigService.isSshUserBlocked(deviceId, "dsh"));
		assertFalse(resultConfigService.isSshUserBlocked(deviceId, "alarm"));
		assertThrows(ApiException.class, () -> resultConfigService.saveConfig(deviceId,
			"ssh.users.list", "1.0.0", Map.of("selected", List.of("alarm")), human),
			"a locally disallowed user cannot be saved in the result config");

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> users = (List<Map<String, Object>>) operationService
			.getDshOperation(operationId, dsh).result().get("users");
		assertEquals(1, users.size(), "local-disallowed user and blacklisted user are removed");
		assertEquals("dsh", users.getFirst().get("username"));

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> rawUsers = (List<Map<String, Object>>) operationService
			.getOperation(operationId).result().get("users");
		assertEquals(3, rawUsers.size(), "human/audit view retains the raw device result");
	}

	@Test
	void deviceInventoryShowsGroupAndDeviceAuthorizationSources() {
		UUID deviceId = insertDevice("source-test");
		AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null,
			"human");
		String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("source-group-" + suffix, "source test"), human);
		capabilityService.addGroupMember(group.id(), deviceId, human);
		capabilityService.putGroupPolicy(group.id(), "ssh.users.list",
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);
		capabilityService.putDevicePolicy(deviceId, "ssh.users.list",
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);

		CapabilityService.DeviceCapabilityInfo info = capabilityService
			.listDeviceCapabilities(deviceId).stream()
			.filter(item -> item.capabilityKey().equals("ssh.users.list"))
			.findFirst()
			.orElseThrow();
		assertTrue(info.effective());
		assertEquals(2, info.sources().size());
		assertTrue(info.sources().stream().anyMatch(source -> "group".equals(source.sourceType())));
		assertTrue(info.sources().stream().anyMatch(source -> "device".equals(source.sourceType())));
		assertEquals("1.0.0", info.version());
		assertEquals("multi_select",
			((Map<?, ?>) info.manifest().get("resultConfig")).get("type"));
	}

	private UUID insertDevice(String suffix) {
		UUID deviceId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO devices(id, name, platform, ssh_port, status, device_token_hash,
				created_at, updated_at)
			VALUES (?, ?, 'linux', 22, 'online', ?, ?, ?)
			""", deviceId.toString(), "ssh-users-test-" + suffix,
			Tokens.sha256Hex("ssh-users-" + suffix), Timestamp.from(now), Timestamp.from(now));
		return deviceId;
	}

	private String rawResult() {
		return """
			{"users":[
			  {"username":"root","uid":0,"home":"/root","shell":"/bin/bash","allowed":true},
			  {"username":"alarm","uid":1000,"home":"/home/alarm","shell":"/bin/bash","allowed":false},
			  {"username":"dsh","uid":1001,"home":"/home/dsh","shell":"/bin/bash","allowed":true}
			]}
			""";
	}
}
