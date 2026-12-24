package dev.dom.server.capability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonObject;
import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.auth.Tokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class CapabilityResourceServiceTests {

	@Autowired
	private CapabilityService capabilityService;

	@Autowired
	private CapabilityOperationService operationService;

	@Autowired
	private CapabilityResourceService resourceService;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void successfulOperationCreatesResourceAndManualRevokeCleansIt() {
		Setup setup = setup("it.manual.");
		AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null, "human");
		CapabilityOperationService.OperationView operation = operationService.createHumanOperation(
			new CapabilityOperationService.OperationCreateRequest(setup.deviceId(), setup.setKey(), "1.0.0",
				Map.of("resource_id", setup.resourceKey(), "expires_at",
					Instant.now().plusSeconds(3600).toString()), "create resource"),
			human);
		JsonObject result = successPayload(operation.id(), Map.of("created_file", true));
		operationService.handleResult(setup.deviceId(), result);

		CapabilityResourceService.ResourceView resource = resourceService.listResources().stream()
			.filter(item -> setup.resourceKey().equals(item.resourceKey()))
			.findFirst()
			.orElseThrow();
		assertEquals("test_resource", resource.resourceType());
		assertEquals("active", resource.status());
		String cleanupParams = jdbc.queryForObject(
			"SELECT cleanup_params FROM capability_resources WHERE id = ?", String.class,
			resource.id().toString());
		assertTrue(cleanupParams.contains("remove_empty_file"));

		CapabilityResourceService.ResourceView requested = resourceService.revoke(resource.id(), human,
			"127.0.0.1");
		assertEquals("cleanup_queued", requested.status());
		UUID cleanupOperationId = UUID.fromString(jdbc.queryForObject(
			"SELECT id FROM capability_operations WHERE resource_id = ? AND requester_type = 'system'"
				+ " ORDER BY created_at DESC LIMIT 1", String.class, resource.id().toString()));
		assertNotNull(cleanupOperationId);
		CapabilityOperationService.OperationView cleanupOperation = operationService.getOperation(cleanupOperationId);
		assertEquals("queued", cleanupOperation.status());
		assertEquals("system", cleanupOperation.approvalMode());
		assertEquals("system", cleanupOperation.requesterType());
		assertEquals(setup.cleanupKey(), cleanupOperation.capabilityKey());
		assertEquals(resource.id(), cleanupOperation.resourceId());

		operationService.handleResult(setup.deviceId(), successPayload(cleanupOperationId, Map.of()));
		CapabilityResourceService.ResourceView cleaned = resourceService.get(resource.id());
		assertEquals("revoked", cleaned.status());
		assertNotNull(cleaned.revokedAt());
	}

	@Test
	void expiredResourceCreatesSystemCleanupWithExpiredReason() {
		Setup setup = setup("it.expire.");
		AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null, "human");
		CapabilityOperationService.OperationView operation = operationService.createHumanOperation(
			new CapabilityOperationService.OperationCreateRequest(setup.deviceId(), setup.setKey(), "1.0.0",
				Map.of("resource_id", setup.resourceKey(), "expires_at",
					Instant.now().minusSeconds(5).toString()), "expired resource"),
			human);
		operationService.handleResult(setup.deviceId(), successPayload(operation.id(), Map.of()));

		CapabilityResourceService.ResourceView resource = resourceService.listResources().stream()
			.filter(item -> setup.resourceKey().equals(item.resourceKey()))
			.findFirst()
			.orElseThrow();
		resourceService.cleanupDueResources();
		CapabilityResourceService.ResourceView queued = resourceService.get(resource.id());
		assertEquals("cleanup_queued", queued.status());
		assertEquals("expired", queued.revokeReason());
		UUID cleanupOperationId = UUID.fromString(jdbc.queryForObject(
			"SELECT id FROM capability_operations WHERE resource_id = ? ORDER BY created_at DESC LIMIT 1",
			String.class, resource.id().toString()));
		operationService.handleResult(setup.deviceId(), successPayload(cleanupOperationId, Map.of()));
		CapabilityResourceService.ResourceView expired = resourceService.get(resource.id());
		assertEquals("expired", expired.status());
	}

	private Setup setup(String prefix) {
		AuthPrincipal principal = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null, "test");
		String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
		String setKey = prefix + "set." + suffix;
		String cleanupKey = prefix + "remove." + suffix;
		String resourceKey = "res-" + suffix;
		UUID deviceId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO devices(id, name, platform, hostname, ssh_port, status, device_token_hash,
				created_at, updated_at)
			VALUES (?, ?, 'linux', 'it-host', 22, 'online', ?, ?, ?)
			""", deviceId.toString(), "it-device-" + suffix, Tokens.sha256Hex("it-" + suffix),
			Timestamp.from(now), Timestamp.from(now));
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			cleanupKey, "Resource cleanup", "test", "1.0.0", "builtin", "single", true, true,
			Map.of("kind", "write"), null), principal);
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			setKey, "Resource set", "test", "1.0.0", "builtin", "single", true, true,
			Map.of(
				"kind", "write",
				"resource", Map.of(
					"type", "test_resource",
					"idParam", "resource_id",
					"expiresAtParam", "expires_at",
					"cleanup", Map.of(
						"capabilityKey", cleanupKey,
						"capabilityVersion", "1.0.0",
						"params", List.of("resource_id"),
						"paramsFromResult", Map.of("remove_empty_file", "created_file")))),
			null), principal);
		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("it-resource-group-" + suffix, "resource test"), principal);
		capabilityService.addGroupMember(group.id(), deviceId, principal);
		capabilityService.putGroupPolicy(group.id(), setKey,
			new CapabilityService.CapabilityPolicyRequest("allow", null), principal);
		return new Setup(deviceId, setKey, cleanupKey, resourceKey);
	}

	private JsonObject successPayload(UUID operationId, Map<String, Object> data) {
		JsonObject payload = new JsonObject();
		payload.addProperty("operation_id", operationId.toString());
		payload.addProperty("status", "ok");
		JsonObject detail = new JsonObject();
		JsonObject dataObject = new JsonObject();
		for (Map.Entry<String, Object> entry : data.entrySet()) {
			if (entry.getValue() instanceof Boolean value) {
				dataObject.addProperty(entry.getKey(), value);
			}
			else {
				dataObject.addProperty(entry.getKey(), String.valueOf(entry.getValue()));
			}
		}
		detail.add("data", dataObject);
		payload.add("detail", detail);
		return payload;
	}

	private record Setup(UUID deviceId, String setKey, String cleanupKey, String resourceKey) {
	}
}
