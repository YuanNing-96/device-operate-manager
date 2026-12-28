package dev.dom.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import dev.dom.server.agent.AgentConnectionRegistry;
import dev.dom.server.audit.AuditService;
import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.auth.Tokens;
import dev.dom.server.capability.CapabilityOperationService;
import dev.dom.server.capability.CapabilityResultConfigService;
import dev.dom.server.capability.CapabilityService;
import dev.dom.server.capability.CapabilityLimitService;
import dev.dom.server.common.ApiException;
import dev.dom.server.device.DeviceMetricAggregationService;
import dev.dom.server.update.AgentUpdateService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class M36BackendTests {

	@Autowired
	private CapabilityService capabilityService;

	@Autowired
	private CapabilityOperationService operationService;

	@Autowired
	private CapabilityLimitService limitService;

	@Autowired
	private CapabilityResultConfigService resultConfigService;

	@Autowired
	private AgentUpdateService agentUpdateService;

	@Autowired
	private DeviceMetricAggregationService aggregationService;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private AuditService auditService;

	@Autowired
	private AgentConnectionRegistry registry;

	@Test
	void zipPublishDeleteAndInputRuleInheritance() throws Exception {
		AuthPrincipal human = human();
		AuthPrincipal dsh = dsh();
		UUID deviceId = device(false);
		String key = "it.m36." + suffix();
		String groupName = "it-m36-group-" + suffix();
		CapabilityService.CapabilityView first = capabilityService.publishZip(
			zip(key, "1.0.0", true), null, human);
		assertEquals(1, first.versions().size());
		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest(groupName, "m36"), human);
		capabilityService.addGroupMember(group.id(), deviceId, human);
		capabilityService.putGroupPolicy(group.id(), key,
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);
		capabilityService.putDevicePolicy(deviceId, key,
			new CapabilityService.CapabilityPolicyRequest("allow",
				Map.of("mode", Map.of("deny", List.of("a")))), human);
		assertThrows(ApiException.class, () -> capabilityService.authorize(deviceId, key, "1.0.0",
			Map.of("mode", "a")));
		assertEquals("1.0.0", capabilityService.authorize(deviceId, key, "1.0.0",
			Map.of("mode", "b")).version());

		capabilityService.publishZip(zip(key, "2.0.0", false), null, human);
		assertEquals(2, capabilityService.getCapability(key).versions().size());
		assertEquals("2.0.0", capabilityService.latestActiveVersion(key).version());
		// The old field rule is retained but is inert after the field type changes.
		capabilityService.authorize(deviceId, key, "2.0.0", Map.of("mode", "a"));

		CapabilityLimitService.LimitView limits = limitService.describe(deviceId, key);
		assertTrue(limits.inputFields().stream().anyMatch(field -> field.key().equals("mode")));
		capabilityService.deleteCapability(key, human);
		assertFalse(capabilityService.listCapabilities().stream()
			.anyMatch(item -> item.key().equals(key)));
		assertThrows(ApiException.class, () -> capabilityService.authorize(deviceId, key, "2.0.0",
			Map.of("mode", "b")));
	}

	@Test
	void deleteGroupKeepsDeviceAndDeviceOverride() {
		AuthPrincipal human = human();
		UUID deviceId = device(false);
		String key = "it.m36.group." + suffix();
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key, "Group delete test", "m36", "1.0.0", "builtin", "single", false, false,
			Map.of("kind", "query"), null), human);
		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("it-m36-delete-" + suffix(), "m36"), human);
		capabilityService.addGroupMember(group.id(), deviceId, human);
		capabilityService.putGroupPolicy(group.id(), key,
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);
		capabilityService.putDevicePolicy(deviceId, key,
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);

		capabilityService.deleteGroup(group.id(), human);

		assertThrows(ApiException.class, () -> capabilityService.getGroup(group.id()));
		assertEquals(0, jdbc.queryForObject(
			"SELECT COUNT(*) FROM device_group_members WHERE group_id = ?",
			Integer.class, group.id().toString()));
		assertEquals(1, jdbc.queryForObject(
			"SELECT COUNT(*) FROM device_capability_policies WHERE device_id = ? AND capability_key = ?",
			Integer.class, deviceId.toString(), key));
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM devices WHERE id = ?",
			Integer.class, deviceId.toString()));
	}

	@Test
	void sandboxDegradedReadOnlyOperationRequiresSingleApproval() {
		AuthPrincipal human = human();
		AuthPrincipal dsh = dsh();
		UUID deviceId = device(false);
		String key = "it.m36.sandbox." + suffix();
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key, "Sandbox test", "m36", "1.0.0", "builtin", "single", false, false,
			Map.of("kind", "query"), null), human);
		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("it-m36-sandbox-" + suffix(), "m36"), human);
		capabilityService.addGroupMember(group.id(), deviceId, human);
		capabilityService.putGroupPolicy(group.id(), key,
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);

		CapabilityOperationService.OperationView pending = operationService.createDshOperation(
			new CapabilityOperationService.OperationCreateRequest(deviceId, key, "1.0.0",
				Map.of("target", "a"), "sandbox degrade"), dsh);
		assertEquals("pending", pending.status());
		assertTrue(pending.warnings().stream().anyMatch(item -> item.contains("只读沙箱")));
		assertThrows(ApiException.class, () -> operationService.approve(pending.id(),
			new CapabilityOperationService.ApprovalRequest("time_window", 300L, null), human));
		CapabilityOperationService.OperationView single = operationService.approve(pending.id(),
			new CapabilityOperationService.ApprovalRequest("single", null, null), human);
		assertEquals("queued", single.status());
		CapabilityOperationService.OperationView second = operationService.createDshOperation(
			new CapabilityOperationService.OperationCreateRequest(deviceId, key, "1.0.0",
				Map.of("target", "a"), "repeat"), dsh);
		assertEquals("pending", second.status());
	}

	@Test
	void inputLimitsEndpointSavesOnlyCandidateFieldRules() {
		AuthPrincipal human = human();
		UUID deviceId = device(false);
		String key = "it.m36.limit." + suffix();
		Map<String, Object> manifest = Map.of(
			"kind", "query",
			"inputSchema", Map.of(
				"type", "object",
				"properties", Map.of(
					"mode", Map.of("type", "string", "enum", List.of("a", "b")),
					"name", Map.of("type", "string"))));
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key, "Limit test", "m36", "1.0.0", "builtin", "single", false, false,
			manifest, null), human);
		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("it-m36-limit-" + suffix(), "m36"), human);
		capabilityService.addGroupMember(group.id(), deviceId, human);
		capabilityService.putGroupPolicy(group.id(), key,
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);

		CapabilityLimitService.LimitView view = limitService.saveInputLimits(deviceId, key,
			new CapabilityLimitService.SaveInputLimitsRequest("1.0.0",
				Map.of("mode", List.of("a"))), human);
		assertTrue(view.inputFields().stream()
			.filter(field -> field.key().equals("mode"))
			.anyMatch(field -> field.denied().contains("a")));
		assertThrows(ApiException.class, () -> capabilityService.authorize(deviceId, key, "1.0.0",
			Map.of("mode", "a")));
		capabilityService.authorize(deviceId, key, "1.0.0", Map.of("mode", "b", "name", "x"));
	}

	@Test
	void capabilityLimitViewSerializesForResultConfigurableCapabilities() throws Exception {
		AuthPrincipal human = human();
		UUID deviceId = device(false);
		String key = "it.m36.serialize." + suffix();
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key, "Serialize limits test", "m36", "1.0.0", "builtin", "single", false, false,
			resultManifest("users", "username"), null), human);
		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("it-m36-serialize-" + suffix(), "m36"), human);
		capabilityService.addGroupMember(group.id(), deviceId, human);
		capabilityService.putGroupPolicy(group.id(), key,
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);

		CapabilityLimitService.LimitView view = limitService.describe(deviceId, key);
		assertNotNull(view.resultSpec());
		String json = tools.jackson.databind.json.JsonMapper.builder().build()
			.writeValueAsString(view);
		assertTrue(json.contains("\"resultSpec\""));
		assertTrue(json.contains("\"multi_select\""));
	}

	@Test
	void resultConfigIsInheritedWhenFieldKeyStaysTheSame() {
		AuthPrincipal human = human();
		UUID deviceId = device(false);
		String key = "it.m36.result." + suffix();
		Map<String, Object> manifest = resultManifest("users", "username");
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key, "Result config test", "m36", "1.0.0", "builtin", "single", false, false,
			manifest, null), human);
		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("it-m36-result-" + suffix(), "m36"), human);
		capabilityService.addGroupMember(group.id(), deviceId, human);
		capabilityService.putGroupPolicy(group.id(), key,
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);

		CapabilityOperationService.OperationView operation = operationService.createHumanOperation(
			new CapabilityOperationService.OperationCreateRequest(deviceId, key, "1.0.0",
				Map.of(), "result fixture"), human);
		JsonObject detail = new JsonObject();
		JsonObject data = new JsonObject();
		JsonArray users = new JsonArray();
		for (String username : List.of("root", "dsh")) {
			JsonObject user = new JsonObject();
			user.addProperty("username", username);
			user.addProperty("allowed", true);
			users.add(user);
		}
		data.add("users", users);
		detail.add("data", data);
		detail.addProperty("stdout", data.toString());
		detail.addProperty("exit_code", 0);
		JsonObject payload = new JsonObject();
		payload.addProperty("operation_id", operation.id().toString());
		payload.addProperty("status", "ok");
		payload.add("detail", detail);
		operationService.handleResult(deviceId, payload);
		resultConfigService.saveConfig(deviceId, key, "1.0.0",
			Map.of("selected", List.of("root")), human);

		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key, "Result config test", "m36", "2.0.0", "builtin", "single", false, false,
			resultManifest("users", "username"), null), human);
		assertEquals(List.of("root"), resultConfigService.config(deviceId, key, "2.0.0")
			.get("selected"));

		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key, "Result config test", "m36", "3.0.0", "builtin", "single", false, false,
			resultManifest("people", "username"), null), human);
		assertEquals(List.of(), resultConfigService.config(deviceId, key, "3.0.0")
			.get("selected"));
	}

	@Test
	void agentUpdateUploadStoresSignedPackage() {
		byte[] bytes = "fake-agent-update".getBytes(StandardCharsets.UTF_8);
		MockMultipartFile file = new MockMultipartFile("package", "dom-agent-update.tar.gz",
			"application/gzip", bytes);
		AgentUpdateService.PackageView view = agentUpdateService.upload(file, "9.9.9", "test",
			human());
		assertEquals("9.9.9", view.version());
		assertEquals(bytes.length, view.sizeBytes());
		assertNotNull(view.signature());
		assertEquals("test", view.notes());
		assertTrue(agentUpdateService.list().packages().stream()
			.anyMatch(item -> item.id().equals(view.id())));
		assertEquals(bytes.length, agentUpdateService.content(view.id()).content().length);
		assertThrows(ApiException.class, () -> agentUpdateService.upload(file, "9.9.8", null,
			human()));
	}

	@Test
	void metricAggregationCreatesMinuteRollupAndRemovesRawRows() {
		UUID deviceId = device(false);
		Instant old = Instant.now().minusSeconds(180);
		jdbc.update("""
			INSERT INTO device_metrics(device_id, collected_at, cpu_percent, mem_percent,
			  disk_percent, uptime_seconds)
			VALUES (?, ?, 10, 20, 30, 40), (?, ?, 30, 40, 50, 60)
			""", deviceId.toString(), Timestamp.from(old), deviceId.toString(),
			Timestamp.from(old.plusSeconds(1)));

		aggregationService.aggregate();

		Map<String, Object> row = jdbc.queryForMap("""
			SELECT cpu_avg, cpu_max, samples FROM device_metric_rollups
			WHERE device_id = ? AND bucket_kind = 'minute' ORDER BY bucket_start DESC LIMIT 1
			""", deviceId.toString());
		assertEquals(20.0, ((Number) row.get("cpu_avg")).doubleValue(), 0.001);
		assertEquals(30.0, ((Number) row.get("cpu_max")).doubleValue(), 0.001);
		assertEquals(2, ((Number) row.get("samples")).intValue());
		assertEquals(0, jdbc.queryForObject(
			"SELECT COUNT(*) FROM device_metrics WHERE device_id = ? AND collected_at < ?",
			Integer.class, deviceId.toString(),
			Timestamp.from(Instant.now().minusSeconds(60))));
	}

	private AuthPrincipal human() {
		return new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null, "tester");
	}

	private AuthPrincipal dsh() {
		return new AuthPrincipal(AuthPrincipal.Kind.DSH, UUID.randomUUID(), null, "tester-dsh");
	}

	private UUID device(boolean sandboxSupported) {
		UUID deviceId = UUID.randomUUID();
		String suffix = suffix();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO devices(id, name, platform, hostname, ssh_port, status,
			  sandbox_supported, device_token_hash, created_at, updated_at)
			VALUES (?, ?, 'linux', 'it-host', 22, 'online', ?, ?, ?, ?)
			""", deviceId.toString(), "it-m36-device-" + suffix,
			sandboxSupported ? 1 : 0, Tokens.sha256Hex("it-m36-" + suffix),
			Timestamp.from(now), Timestamp.from(now));
		return deviceId;
	}

	private String suffix() {
		return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
	}

	private Map<String, Object> resultManifest(String itemsPath, String valueField) {
		return Map.of(
			"kind", "query",
			"outputSchema", Map.of(
				"type", "object",
				"properties", Map.of(
					"users", Map.of("type", "array"))),
			"resultConfig", Map.of(
				"type", "multi_select",
				"mode", "blacklist",
				"label", "禁止的用户",
				"itemsPath", itemsPath,
				"valueField", valueField,
				"labelField", valueField,
				"includeWhen", Map.of("field", "allowed", "equals", true)));
	}

	private byte[] zip(String key, String version, boolean enumMode) throws Exception {
		JsonObject inputSchema = new JsonObject();
		inputSchema.addProperty("type", "object");
		JsonObject properties = new JsonObject();
		JsonObject mode = new JsonObject();
		mode.addProperty("type", "string");
		if (enumMode) {
			var values = new com.google.gson.JsonArray();
			values.add("a");
			values.add("b");
			mode.add("enum", values);
		}
		properties.add("mode", mode);
		inputSchema.add("properties", properties);
		JsonObject manifest = new JsonObject();
		manifest.addProperty("kind", "query");
		manifest.addProperty("entrypoint", "bin/run.sh");
		manifest.add("inputSchema", inputSchema);

		JsonObject descriptor = new JsonObject();
		descriptor.addProperty("key", key);
		descriptor.addProperty("name", "M36 zip test");
		descriptor.addProperty("version", version);
		descriptor.addProperty("queryMode", "single");
		descriptor.addProperty("mutatesState", false);
		descriptor.addProperty("requiresSudo", false);
		descriptor.add("manifest", manifest);

		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
			add(zip, "manifest.json", descriptor.toString().getBytes(StandardCharsets.UTF_8));
			add(zip, "bin/run.sh", "#!/bin/sh\nprintf '{}'\n".getBytes(StandardCharsets.UTF_8));
		}
		return output.toByteArray();
	}

	private void add(ZipOutputStream zip, String name, byte[] content) throws Exception {
		ZipEntry entry = new ZipEntry(name);
		zip.putNextEntry(entry);
		zip.write(content);
		zip.closeEntry();
	}
}
