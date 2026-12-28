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
class CapabilityServiceTests {

	@Autowired
	private CapabilityService capabilityService;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void resolvesGroupAndDevicePoliciesAndMergesParameters() {
		AuthPrincipal principal = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null, "test");
		String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
		String allowedKey = "it.allowed." + suffix;
		String deniedKey = "it.denied." + suffix;
		UUID deviceId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO devices(id, name, platform, hostname, ssh_port, status, device_token_hash,
				created_at, updated_at)
			VALUES (?, ?, 'linux', 'it-host', 22, 'online', ?, ?, ?)
			""", deviceId.toString(), "it-device-" + suffix, Tokens.sha256Hex("it-" + suffix),
			Timestamp.from(now), Timestamp.from(now));

		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			allowedKey, "Allowed test capability", "test", "1.0.0", "builtin", "single",
			false, false, Map.of("kind", "query"), null), principal);
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			deniedKey, "Denied test capability", "test", "1.0.0", "builtin", "single",
			false, false, Map.of("kind", "query"), null), principal);

		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("it-group-" + suffix, "integration test"), principal);
		capabilityService.addGroupMember(group.id(), deviceId, principal);
		capabilityService.putGroupPolicy(group.id(), allowedKey,
			new CapabilityService.CapabilityPolicyRequest("allow",
				Map.of("services", Map.of("allow", List.of("sshd", "nginx")))), principal);
		capabilityService.putGroupPolicy(group.id(), deniedKey,
			new CapabilityService.CapabilityPolicyRequest("allow", null), principal);
		capabilityService.putDevicePolicy(deviceId, allowedKey,
			new CapabilityService.CapabilityPolicyRequest("allow",
				Map.of("services", Map.of("allow", List.of("docker"), "deny", List.of("nginx")))), principal);
		capabilityService.putDevicePolicy(deviceId, deniedKey,
			new CapabilityService.CapabilityPolicyRequest("deny", null), principal);

		List<CapabilityService.EffectiveCapabilityView> effective =
			capabilityService.effectiveCapabilities(deviceId);
		assertEquals(1, effective.size());
		assertEquals(allowedKey, effective.getFirst().capabilityKey());
		assertFalse(effective.getFirst().mutatesState());
		assertFalse(effective.getFirst().requiresSudo());
		assertTrue(effective.getFirst().sandbox());
		assertTrue(capabilityService.getCapability(allowedKey).versions().getFirst().sandbox());

		@SuppressWarnings("unchecked")
		Map<String, Object> services = (Map<String, Object>) effective.getFirst().parameterPolicy()
			.get("services");
		@SuppressWarnings("unchecked")
		List<String> allow = (List<String>) services.get("allow");
		assertEquals(List.of("docker"), allow);
		assertEquals(List.of("nginx"), services.get("deny"));
	}
}
