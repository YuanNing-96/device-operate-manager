package dev.dom.server.capability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.auth.Tokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class SshUserWarningTests {

	@Autowired
	private CapabilityService capabilityService;

	@Autowired
	private CapabilityOperationService operationService;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void blacklistedSshUserWarnsAndForcesManualApproval() {
		AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null,
			"human");
		AuthPrincipal dsh = new AuthPrincipal(AuthPrincipal.Kind.DSH, UUID.randomUUID(), null, "dsh");
		String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
		UUID deviceId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO devices(id, name, platform, ssh_port, status,
				device_token_hash, created_at, updated_at)
			VALUES (?, ?, 'linux', 22, 'online', ?, ?, ?)
			""", deviceId.toString(), "warning-device-" + suffix,
			Tokens.sha256Hex("warning-" + suffix), Timestamp.from(now), Timestamp.from(now));
		jdbc.update("""
			INSERT INTO device_capability_result_configs(id, device_id, capability_key,
				capability_version, config, created_at, updated_at)
			VALUES (?, ?, 'ssh.users.list', '1.0.0', JSON_OBJECT('selected', JSON_ARRAY('root')), ?, ?)
			""", UUID.randomUUID().toString(), deviceId.toString(), Timestamp.from(now),
			Timestamp.from(now));

		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("warning-group-" + suffix, "warning test"), human);
		capabilityService.addGroupMember(group.id(), deviceId, human);
		capabilityService.putGroupPolicy(group.id(), "authorized_keys.set",
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);

		CapabilityService.EffectiveCapabilityView capability = capabilityService
			.effectiveCapabilities(deviceId).stream()
			.filter(item -> item.capabilityKey().equals("authorized_keys.set"))
			.findFirst()
			.orElseThrow();
		Map<String, Object> params = Map.of(
			"ssh_user", "root",
			"key_id", "warning-" + suffix,
			"public_key", "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl",
			"expires_at", now.plusSeconds(3600).toString());

		CapabilityOperationService.OperationView pending = operationService.createDshOperation(
			new CapabilityOperationService.OperationCreateRequest(deviceId,
				capability.capabilityKey(), capability.version(), params, "warning test"), dsh);
		assertEquals("pending", pending.status());
		assertFalse(pending.warnings().isEmpty());
		assertTrue(pending.warnings().getFirst().contains("已被服务端禁止"));

		CapabilityOperationService.OperationView approved = operationService.approve(pending.id(),
			new CapabilityOperationService.ApprovalRequest("time_window", 300L, "warning override"),
			human);
		assertEquals("queued", approved.status());
		assertFalse(approved.warnings().isEmpty());

		CapabilityOperationService.OperationView repeat = operationService.createDshOperation(
			new CapabilityOperationService.OperationCreateRequest(deviceId,
				capability.capabilityKey(), capability.version(), params, "repeat warning test"), dsh);
		assertEquals("pending", repeat.status(), "a matching consent must not bypass the warning");
	}
}
