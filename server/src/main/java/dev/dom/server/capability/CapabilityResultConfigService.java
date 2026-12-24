package dev.dom.server.capability;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import dev.dom.server.audit.AuditService;
import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CapabilityResultConfigService {

	public static final String SSH_USERS_CAPABILITY = "ssh.users.list";

	private final JdbcTemplate jdbc;
	private final Gson gson;
	private final AuditService audit;
	private final CapabilityService capabilityService;

	public CapabilityResultConfigService(JdbcTemplate jdbc, Gson gson, AuditService audit,
			CapabilityService capabilityService) {
		this.jdbc = jdbc;
		this.gson = gson;
		this.audit = audit;
		this.capabilityService = capabilityService;
	}

	public record ResultOptionView(
		String value,
		String label,
		boolean selectable,
		boolean selected,
		Map<String, Object> detail) {
	}

	public record LatestResult(
		UUID operationId,
		Instant finishedAt,
		Map<String, Object> result) {
	}

	public record ResultDetails(
		CapabilityResultConfigSpec.Spec spec,
		Map<String, Object> config,
		List<ResultOptionView> options,
		LatestResult latest,
		Map<String, Object> processedResult) {
	}

	@Transactional(readOnly = true)
	public CapabilityResultConfigSpec.Spec spec(String capabilityKey, String capabilityVersion) {
		CapabilityService.CapabilityVersionView version = capabilityService.getVersion(
			capabilityKey, capabilityVersion);
		return CapabilityResultConfigSpec.fromManifest(version.manifest());
	}

	@Transactional(readOnly = true)
	public LatestResult latestSuccess(UUID deviceId, String capabilityKey, String capabilityVersion) {
		List<LatestResult> rows = jdbc.query("""
			SELECT id, finished_at, result FROM capability_operations
			WHERE device_id = ? AND capability_key = ? AND capability_version = ?
			  AND status = 'succeeded' AND result IS NOT NULL
			ORDER BY finished_at DESC, created_at DESC LIMIT 1
			""", (rs, rowNum) -> new LatestResult(
			UUID.fromString(rs.getString("id")),
			rs.getTimestamp("finished_at") == null ? null : rs.getTimestamp("finished_at").toInstant(),
			map(rs.getString("result"))), deviceId.toString(), capabilityKey, capabilityVersion);
		return rows.isEmpty() ? null : rows.getFirst();
	}

	@Transactional(readOnly = true)
	public Map<String, Object> config(UUID deviceId, String capabilityKey, String capabilityVersion) {
		List<String> rows = jdbc.query("""
			SELECT config FROM device_capability_result_configs
			WHERE device_id = ? AND capability_key = ? AND capability_version = ?
			""", (rs, rowNum) -> rs.getString("config"), deviceId.toString(), capabilityKey,
			capabilityVersion);
		if (rows.isEmpty()) {
			return new LinkedHashMap<>(Map.of("selected", List.of()));
		}
		Map<String, Object> loaded = map(rows.getFirst());
		if (loaded == null) {
			return new LinkedHashMap<>(Map.of("selected", List.of()));
		}
		return new LinkedHashMap<>(loaded);
	}

	@Transactional(readOnly = true)
	public ResultDetails describe(UUID deviceId, String capabilityKey, String capabilityVersion) {
		CapabilityResultConfigSpec.Spec spec = spec(capabilityKey, capabilityVersion);
		if (spec == null) {
			return null;
		}
		Map<String, Object> config = config(deviceId, capabilityKey, capabilityVersion);
		LatestResult latest = latestSuccess(deviceId, capabilityKey, capabilityVersion);
		List<ResultOptionView> options = latest == null ? List.of()
			: options(spec, latest.result(), config);
		Map<String, Object> processed = latest == null ? null
			: apply(spec, latest.result(), config);
		return new ResultDetails(spec, config, options, latest, processed);
	}

	@Transactional(readOnly = true)
	public List<ResultOptionView> options(CapabilityResultConfigSpec.Spec spec, Map<String, Object> raw,
			Map<String, Object> config) {
		if (spec == null || raw == null) {
			return List.of();
		}
		Map<String, Object> payload = payload(raw);
		JsonElement tree = gson.toJsonTree(payload);
		if (!tree.isJsonObject()) {
			return List.of();
		}
		Set<String> selected = selected(config);
		JsonArray items = CapabilityResultConfigSpec.items(tree.getAsJsonObject(), spec);
		List<ResultOptionView> result = new ArrayList<>();
		for (JsonElement item : items) {
			if (!item.isJsonObject()) {
				continue;
			}
			JsonObject object = item.getAsJsonObject();
			String value = CapabilityResultConfigSpec.value(object, spec.valueField());
			if (value == null || value.isBlank()) {
				continue;
			}
			String label = CapabilityResultConfigSpec.value(object, spec.labelField());
			result.add(new ResultOptionView(value, label == null ? value : label,
				CapabilityResultConfigSpec.selectable(object, spec), selected.contains(value),
				gson.fromJson(object, new TypeToken<Map<String, Object>>() { }.getType())));
		}
		return result;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> apply(UUID deviceId, String capabilityKey, String capabilityVersion,
			Map<String, Object> result) {
		if (result == null) {
			return null;
		}
		CapabilityResultConfigSpec.Spec spec = spec(capabilityKey, capabilityVersion);
		if (spec == null) {
			return result;
		}
		return apply(spec, result, config(deviceId, capabilityKey, capabilityVersion));
	}

	@Transactional(readOnly = true)
	public boolean isSshUserBlocked(UUID deviceId, String username) {
		if (username == null || username.isBlank()) {
			return false;
		}
		try {
			CapabilityService.CapabilityVersionView version =
				capabilityService.latestActiveVersion(SSH_USERS_CAPABILITY);
			return selected(config(deviceId, SSH_USERS_CAPABILITY, version.version())).contains(username);
		}
		catch (ApiException ex) {
			return false;
		}
	}

	@Transactional
	public Map<String, Object> saveConfig(UUID deviceId, String capabilityKey, String capabilityVersion,
			Map<String, Object> requested, AuthPrincipal principal) {
		ensureDevice(deviceId);
		CapabilityResultConfigSpec.Spec spec = spec(capabilityKey, capabilityVersion);
		if (spec == null) {
			throw ApiException.conflict("result_not_configurable", "这个能力的返回结果不可配置");
		}
		if (!spec.multiSelect()) {
			throw ApiException.badRequest("unsupported_result_config", "不支持的结果配置类型");
		}
		if (requested == null) {
			throw ApiException.badRequest("invalid_result_config", "结果配置不能为空");
		}
		Object rawSelected = requested.get("selected");
		if (rawSelected == null) {
			rawSelected = List.of();
		}
		if (!(rawSelected instanceof List<?> selectedList)) {
			throw ApiException.badRequest("invalid_result_config", "selected 必须是数组");
		}
		LatestResult latest = latestSuccess(deviceId, capabilityKey, capabilityVersion);
		if (latest == null) {
			throw ApiException.conflict("result_config_requires_result",
				"请先执行一次该能力获取候选结果，再保存配置");
		}
		Map<String, Object> latestConfig = config(deviceId, capabilityKey, capabilityVersion);
		List<ResultOptionView> available = options(spec, latest.result(), latestConfig);
		Set<String> selectable = new LinkedHashSet<>();
		for (ResultOptionView option : available) {
			if (option.selectable()) {
				selectable.add(option.value());
			}
		}
		LinkedHashSet<String> selected = new LinkedHashSet<>();
		for (Object value : selectedList) {
			if (!(value instanceof String text) || text.isBlank()) {
				throw ApiException.badRequest("invalid_result_config", "selected 只能包含非空字符串");
			}
			if (!selectable.contains(text)) {
				throw ApiException.badRequest("invalid_result_config", "结果配置包含当前不可选择的项: " + text);
			}
			selected.add(text);
		}
		if (selected.size() > 256) {
			throw ApiException.badRequest("too_many_result_selections", "结果配置选项过多");
		}
		List<String> stored = selected.stream().sorted().toList();
		Map<String, Object> normalized = new LinkedHashMap<>();
		normalized.put("selected", stored);
		Instant now = Instant.now();
		Integer count = jdbc.queryForObject("""
			SELECT COUNT(*) FROM device_capability_result_configs
			WHERE device_id = ? AND capability_key = ? AND capability_version = ?
			""", Integer.class, deviceId.toString(), capabilityKey, capabilityVersion);
		if (count == null || count == 0) {
			jdbc.update("""
				INSERT INTO device_capability_result_configs(id, device_id, capability_key,
					capability_version, config, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?)
				""", UUID.randomUUID().toString(), deviceId.toString(), capabilityKey,
				capabilityVersion, gson.toJson(normalized), Timestamp.from(now), Timestamp.from(now));
		}
		else {
			jdbc.update("""
				UPDATE device_capability_result_configs
				SET config = ?, updated_at = ?
				WHERE device_id = ? AND capability_key = ? AND capability_version = ?
				""", gson.toJson(normalized), Timestamp.from(now), deviceId.toString(), capabilityKey,
				capabilityVersion);
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("capabilityKey", capabilityKey);
		details.put("capabilityVersion", capabilityVersion);
		details.put("selected", stored);
		audit.log("user", principal == null ? null : principal.id().toString(),
			"capability.result_config.updated", "device", deviceId.toString(), details, null);
		return normalized;
	}

	private Map<String, Object> apply(CapabilityResultConfigSpec.Spec spec, Map<String, Object> raw,
			Map<String, Object> config) {
		if (raw == null) {
			return null;
		}
		Map<String, Object> payload = payload(raw);
		Map<String, Object> filteredPayload = filterPayload(spec, payload, config);
		if (payload == raw) {
			return filteredPayload;
		}
		JsonObject wrapper = gson.toJsonTree(raw).getAsJsonObject();
		wrapper.add("data", gson.toJsonTree(filteredPayload));
		JsonElement filteredTree = gson.toJsonTree(filteredPayload);
		JsonElement filteredItems = CapabilityResultConfigSpec.getPath(filteredTree, spec.itemsPath());
		setPath(wrapper, spec.itemsPath(),
			filteredItems == null ? new JsonArray() : filteredItems);
		if (wrapper.has("stdout")) {
			wrapper.addProperty("stdout", gson.toJson(filteredPayload));
		}
		return gson.fromJson(wrapper, new TypeToken<Map<String, Object>>() { }.getType());
	}

	private Map<String, Object> filterPayload(CapabilityResultConfigSpec.Spec spec,
			Map<String, Object> raw, Map<String, Object> config) {
		JsonElement tree = gson.toJsonTree(raw);
		if (!tree.isJsonObject()) {
			return raw;
		}
		JsonObject root = tree.getAsJsonObject();
		JsonArray items = CapabilityResultConfigSpec.items(root, spec);
		Set<String> selected = selected(config);
		JsonArray filtered = new JsonArray();
		for (JsonElement item : items) {
			if (!item.isJsonObject()) {
				continue;
			}
			JsonObject object = item.getAsJsonObject();
			if (!CapabilityResultConfigSpec.selectable(object, spec)) {
				continue;
			}
			String value = CapabilityResultConfigSpec.value(object, spec.valueField());
			if (value != null && selected.contains(value)) {
				continue;
			}
			filtered.add(object);
		}
		setPath(root, spec.itemsPath(), filtered);
		return gson.fromJson(root, new TypeToken<Map<String, Object>>() { }.getType());
	}

	private Map<String, Object> payload(Map<String, Object> raw) {
		Object data = raw.get("data");
		if (data instanceof Map<?, ?> && raw.containsKey("stdout") && raw.containsKey("exit_code")) {
			return gson.fromJson(gson.toJsonTree(data),
				new TypeToken<Map<String, Object>>() { }.getType());
		}
		return raw;
	}

	private void setPath(JsonObject root, String path, JsonElement value) {
		String[] segments = path.split("\\.");
		JsonObject parent = root;
		for (int i = 0; i < segments.length - 1; i++) {
			JsonElement child = parent.get(segments[i]);
			if (child == null || !child.isJsonObject()) {
				return;
			}
			parent = child.getAsJsonObject();
		}
		parent.add(segments[segments.length - 1], value);
	}

	private Set<String> selected(Map<String, Object> config) {
		if (config == null) {
			return Set.of();
		}
		Object raw = config.get("selected");
		if (!(raw instanceof List<?> values)) {
			return Set.of();
		}
		LinkedHashSet<String> result = new LinkedHashSet<>();
		for (Object value : values) {
			if (value instanceof String text && !text.isBlank()) {
				result.add(text);
			}
		}
		return result;
	}

	private void ensureDevice(UUID deviceId) {
		if (deviceId == null) {
			throw ApiException.badRequest("invalid_device", "设备 ID 不能为空");
		}
		Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM devices WHERE id = ?",
			Integer.class, deviceId.toString());
		if (count == null || count == 0) {
			throw ApiException.notFound("device_not_found", "设备不存在");
		}
	}

	private Map<String, Object> map(String json) {
		if (json == null || json.isBlank()) {
			return null;
		}
		return gson.fromJson(json, new TypeToken<Map<String, Object>>() { }.getType());
	}
}
