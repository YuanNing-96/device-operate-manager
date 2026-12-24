package dev.dom.server.capability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonObject;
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
class CapabilityOperationServiceTests {

	@Autowired
	private CapabilityService capabilityService;

	@Autowired
	private CapabilityOperationService operationService;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void operationUsesConsentOnlyAfterApprovalAndExactParams() {
		Setup setup = setup("it.read.", false);
		AuthPrincipal machine = new AuthPrincipal(AuthPrincipal.Kind.MACHINE,
			UUID.randomUUID(), null, "machine");
		AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN,
			UUID.randomUUID(), null, "human");
		Map<String, Object> params = Map.of("target", "a");

		CapabilityOperationService.OperationView pending = operationService.createMachineOperation(
			new CapabilityOperationService.OperationCreateRequest(
				setup.deviceId(), setup.capabilityKey(), "1.0.0", params, "test"), machine);
		assertEquals("pending", pending.status());
		assertNull(pending.approvalMode());

		CapabilityOperationService.OperationView approved = operationService.approve(pending.id(),
			new CapabilityOperationService.ApprovalRequest("time_window", 300L, "integration"), human);
		assertEquals("queued", approved.status());
		assertEquals("time_window", approved.approvalMode());
		assertNotNull(approved.consentId());

		CapabilityOperationService.OperationView auto = operationService.createMachineOperation(
			new CapabilityOperationService.OperationCreateRequest(
				setup.deviceId(), setup.capabilityKey(), "1.0.0", Map.of("target", "a"), "repeat"),
			machine);
		assertEquals("queued", auto.status());
		assertEquals(approved.consentId(), auto.consentId());

		CapabilityOperationService.OperationView different = operationService.createMachineOperation(
			new CapabilityOperationService.OperationCreateRequest(
				setup.deviceId(), setup.capabilityKey(), "1.0.0", Map.of("target", "b"), "different"),
			machine);
		assertEquals("pending", different.status());
		assertNull(different.consentId());

		CapabilityOperationService.OperationView direct = operationService.createHumanOperation(
			new CapabilityOperationService.OperationCreateRequest(
				setup.deviceId(), setup.capabilityKey(), "1.0.0", Map.of("target", "a"), "direct"),
			human);
		assertEquals("queued", direct.status());
		assertEquals("direct", direct.approvalMode());

		operationService.revokeConsent(approved.consentId(), human);
		CapabilityOperationService.OperationView afterRevoke = operationService.createMachineOperation(
			new CapabilityOperationService.OperationCreateRequest(
				setup.deviceId(), setup.capabilityKey(), "1.0.0", Map.of("target", "a"), "after revoke"),
			machine);
		assertEquals("pending", afterRevoke.status());
	}

	@Test
	void writeCapabilityRejectsPermanentConsent() {
		Setup setup = setup("it.write.", true);
		AuthPrincipal machine = new AuthPrincipal(AuthPrincipal.Kind.MACHINE,
			UUID.randomUUID(), null, "machine");
		AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN,
			UUID.randomUUID(), null, "human");
		CapabilityOperationService.OperationView pending = operationService.createMachineOperation(
			new CapabilityOperationService.OperationCreateRequest(
				setup.deviceId(), setup.capabilityKey(), "1.0.0", Map.of(), "write"),
			machine);
		assertThrows(ApiException.class, () -> operationService.approve(pending.id(),
			new CapabilityOperationService.ApprovalRequest("permanent", null, null), human));
		CapabilityOperationService.OperationView single = operationService.approve(pending.id(),
			new CapabilityOperationService.ApprovalRequest("single", null, "single write"), human);
		assertEquals("queued", single.status());
		assertEquals("single", single.approvalMode());
		assertNull(single.consentId());
	}

	@Test
	void parameterPolicyIsAppliedBeforeTicketCreation() {
		Setup setup = setup("it.params.", false);
		capabilityService.putGroupPolicy(setup.groupId(), setup.capabilityKey(),
			new CapabilityService.CapabilityPolicyRequest("allow",
				Map.of("services", Map.of("allow", List.of("sshd")))), null);
		AuthPrincipal machine = new AuthPrincipal(AuthPrincipal.Kind.MACHINE,
			UUID.randomUUID(), null, "machine");
		assertThrows(ApiException.class, () -> operationService.createMachineOperation(
			new CapabilityOperationService.OperationCreateRequest(setup.deviceId(), setup.capabilityKey(),
				"1.0.0", Map.of("services", List.of("nginx")), "blocked"), machine));
		CapabilityOperationService.OperationView allowed = operationService.createMachineOperation(
			new CapabilityOperationService.OperationCreateRequest(setup.deviceId(), setup.capabilityKey(),
				"1.0.0", Map.of("services", List.of("sshd")), "allowed"), machine);
		assertTrue(List.of("pending", "queued").contains(allowed.status()));
	}

	@Test
	void recordsAgentResultOnceAndIgnoresDuplicates() {
		Setup setup = setup("it.result.", false);
		AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null, "human");
		CapabilityOperationService.OperationView queued = operationService.createHumanOperation(
			new CapabilityOperationService.OperationCreateRequest(setup.deviceId(), setup.capabilityKey(),
				"1.0.0", Map.of("target", "a"), "direct result"), human);
		assertEquals("queued", queued.status());

		JsonObject payload = new JsonObject();
		payload.addProperty("operation_id", queued.id().toString());
		payload.addProperty("status", "ok");
		JsonObject detail = new JsonObject();
		detail.addProperty("activeState", "active");
		payload.add("detail", detail);
		operationService.handleResult(setup.deviceId(), payload);
		CapabilityOperationService.OperationView completed = operationService.getOperation(queued.id());
		assertEquals("succeeded", completed.status());
		assertEquals("active", completed.result().get("activeState"));
		assertNotNull(completed.finishedAt());

		operationService.handleResult(setup.deviceId(), payload);
		CapabilityOperationService.OperationView afterDuplicate = operationService.getOperation(queued.id());
		assertEquals("succeeded", afterDuplicate.status());
		assertEquals(completed.finishedAt(), afterDuplicate.finishedAt());
	}

	@Test
	void pendingOperationExpiresAfterApprovalWindow() {
		Setup setup = setup("it.expiry.", false);
		AuthPrincipal machine = new AuthPrincipal(AuthPrincipal.Kind.MACHINE, UUID.randomUUID(), null,
			"machine");
		AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null, "human");
		CapabilityOperationService.OperationView pending = operationService.createMachineOperation(
			new CapabilityOperationService.OperationCreateRequest(setup.deviceId(), setup.capabilityKey(),
				"1.0.0", Map.of(), "expiry test"), machine);
		assertEquals("pending", pending.status());
		assertNotNull(pending.expiresAt());
		jdbc.update("UPDATE capability_operations SET expires_at = ? WHERE id = ?",
			Timestamp.from(Instant.now().minusSeconds(1)), pending.id().toString());
		operationService.expirePending();
		assertEquals("expired", operationService.getOperation(pending.id()).status());
		assertThrows(ApiException.class, () -> operationService.approve(pending.id(),
			new CapabilityOperationService.ApprovalRequest("single", null, null), human));
	}

	private Setup setup(String prefix, boolean mutatesState) {
		AuthPrincipal principal = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null, "test");
		String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
		String key = prefix + suffix;
		UUID deviceId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO devices(id, name, platform, hostname, ssh_port, status, device_token_hash,
				created_at, updated_at)
			VALUES (?, ?, 'linux', 'it-host', 22, 'online', ?, ?, ?)
			""", deviceId.toString(), "it-device-" + suffix, Tokens.sha256Hex("it-" + suffix),
			Timestamp.from(now), Timestamp.from(now));
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key, "Operation test capability", "test", "1.0.0", "builtin", "single",
			mutatesState, false, Map.of("kind", "query"), null), principal);
		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("it-op-group-" + suffix, "operation test"), principal);
		capabilityService.addGroupMember(group.id(), deviceId, principal);
		capabilityService.putGroupPolicy(group.id(), key,
			new CapabilityService.CapabilityPolicyRequest("allow", null), principal);
		return new Setup(deviceId, group.id(), key);
	}

	private record Setup(UUID deviceId, UUID groupId, String capabilityKey) {
	}
}
