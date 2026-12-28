package dev.dom.server.capability;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
public class CapabilityLimitService {

	private final JdbcTemplate jdbc;
	private final Gson gson;
	private final AuditService audit;
	private final CapabilityService capabilityService;
	private final CapabilityResultConfigService resultConfigService;

	public CapabilityLimitService(JdbcTemplate jdbc, Gson gson, AuditService audit,
			CapabilityService capabilityService, CapabilityResultConfigService resultConfigService) {
		this.jdbc = jdbc;
		this.gson = gson;
		this.audit = audit;
		this.capabilityService = capabilityService;
		this.resultConfigService = resultConfigService;
	}

	public record InputFieldView(
		String key,
		String label,
		String type,
		boolean required,
		List<String> candidates,
		List<String> denied,
		boolean restrictable,
		String description) {
	}

	public record OutputFieldView(
		String key,
		String label,
		String type,
		boolean filterable,
		List<CapabilityResultConfigService.ResultOptionView> options,
		String description) {
	}

	public record ResultSpecView(String type, String mode, String label) {
	}

	public record LimitView(
		UUID deviceId,
		String capabilityKey,
		String name,
		String summary,
		String capabilityVersion,
		boolean effective,
		Map<String, Object> manifest,
		List<InputFieldView> inputFields,
		List<OutputFieldView> outputFields,
		ResultSpecView resultSpec,
		Map<String, Object> parameterPolicy,
		Map<String, Object> resultConfig,
		List<String> invalidRules,
		CapabilityResultConfigService.LatestResult latestResult) {
	}

	public record SaveInputLimitsRequest(String capabilityVersion, Map<String, List<String>> denied) {
	}

	@Transactional(readOnly = true)
	public LimitView describe(UUID deviceId, String capabilityKey) {
		CapabilityService.DeviceCapabilityInfo info = capabilityService.listDeviceCapabilities(deviceId)
			.stream().filter(item -> item.capabilityKey().equals(capabilityKey)).findFirst()
			.orElseThrow(() -> ApiException.notFound("capability_not_found", "能力不存在"));
		CapabilityService.EffectiveCapabilityView effective = capabilityService
			.effectiveCapabilities(deviceId).stream()
			.filter(item -> item.capabilityKey().equals(capabilityKey)).findFirst().orElse(null);
		Map<String, Object> parameterPolicy = effective == null ? null : effective.parameterPolicy();
		CapabilityResultConfigSpec.Spec spec = null;
		try {
			spec = CapabilityResultConfigSpec.fromManifest(info.manifest());
		}
		catch (IllegalArgumentException ignored) {
			// Old rows are display-only; publication validates new rows.
		}
		CapabilityResultConfigService.LatestResult latest = resultConfigService.latestSuccess(
			deviceId, capabilityKey, info.version());
		CapabilityResultConfigService.ResultDetails details = spec == null ? null
			: resultConfigService.describe(deviceId, capabilityKey, info.version());
		if (details != null) {
			latest = details.latest();
		}
		Map<String, Object> payload = latest == null ? null : payload(latest.result());
		List<InputFieldView> inputs = inputFields(info.manifest(), parameterPolicy, payload);
		List<OutputFieldView> outputs = outputFields(info.manifest(), details, spec);
		List<String> invalidRules = invalidRules(info.manifest(), parameterPolicy);
		ResultSpecView resultSpec = spec == null ? null
			: new ResultSpecView(spec.type(), spec.mode(), spec.label());
		return new LimitView(deviceId, capabilityKey, info.name(), info.summary(), info.version(),
			info.effective(), info.manifest(), inputs, outputs, resultSpec, parameterPolicy,
			details == null ? null : details.config(), invalidRules, latest);
	}

	@Transactional
	public LimitView saveInputLimits(UUID deviceId, String capabilityKey,
			SaveInputLimitsRequest request, AuthPrincipal principal) {
		if (request == null) {
			throw ApiException.badRequest("invalid_limits", "输入限制不能为空");
		}
		CapabilityService.EffectiveCapabilityView capability = capabilityService
			.effectiveCapabilities(deviceId).stream()
			.filter(item -> item.capabilityKey().equals(capabilityKey)).findFirst()
			.orElseThrow(() -> ApiException.forbidden("capability_not_effective",
				"该能力未对这台设备生效，不能设置输入限制"));
		String version = request.capabilityVersion() == null ? capability.version()
			: request.capabilityVersion().trim();
		if (!version.equals(capability.version())) {
			throw ApiException.conflict("capability_version_mismatch",
				"能力版本已变化，请刷新后再设置");
		}
		CapabilityResultConfigService.LatestResult latest = resultConfigService.latestSuccess(
			deviceId, capabilityKey, version);
		Map<String, Object> payload = latest == null ? null : payload(latest.result());
		Map<String, List<String>> candidates = candidateMap(capability.manifest(), payload);
		Map<String, Object> existing = existingParameterPolicy(deviceId, capabilityKey);
		Map<String, Object> normalized = new LinkedHashMap<>();
		Map<String, List<String>> denied = request.denied() == null ? Map.of() : request.denied();
		for (Map.Entry<String, Object> entry : existing.entrySet()) {
			CapabilityFieldCatalog.Field field = CapabilityFieldCatalog.inputFields(capability.manifest())
				.stream().filter(item -> item.key().equals(entry.getKey())).findFirst().orElse(null);
			if (field == null || !field.restrictable()) {
				continue;
			}
			Map<String, Object> rule = new LinkedHashMap<>();
			if (entry.getValue() instanceof Map<?, ?> oldRule && oldRule.get("allow") instanceof List<?> allow) {
				rule.put("allow", allow);
			}
			List<String> values = denied.getOrDefault(entry.getKey(), List.of());
			if (values != null && !values.isEmpty()) {
				List<String> checked = validateValues(entry.getKey(), values,
					candidates.getOrDefault(entry.getKey(), List.of()));
				rule.put("deny", checked);
			}
			if (!rule.isEmpty()) {
				normalized.put(entry.getKey(), rule);
			}
		}
		for (Map.Entry<String, List<String>> entry : denied.entrySet()) {
			if (normalized.containsKey(entry.getKey()) || entry.getValue() == null
					|| entry.getValue().isEmpty()) {
				continue;
			}
			CapabilityFieldCatalog.Field field = CapabilityFieldCatalog.inputFields(capability.manifest())
				.stream().filter(item -> item.key().equals(entry.getKey())).findFirst().orElse(null);
			if (field == null || !field.restrictable()) {
				throw ApiException.badRequest("invalid_input_limit",
					"字段 " + entry.getKey() + " 不支持输入限制");
			}
			List<String> checked = validateValues(entry.getKey(), entry.getValue(),
				candidates.getOrDefault(entry.getKey(), List.of()));
			Map<String, Object> rule = new LinkedHashMap<>();
			rule.put("deny", checked);
			normalized.put(entry.getKey(), rule);
		}
		Integer count = jdbc.queryForObject("""
			SELECT COUNT(*) FROM device_capability_policies
			WHERE device_id = ? AND capability_key = ?
			""", Integer.class, deviceId.toString(), capabilityKey);
		Instant now = Instant.now();
		String policyJson = normalized.isEmpty() ? null : gson.toJson(normalized);
		if (count == null || count == 0) {
			jdbc.update("""
				INSERT INTO device_capability_policies(id, device_id, capability_key, effect,
					parameter_policy, created_at, updated_at)
				VALUES (?, ?, ?, 'allow', ?, ?, ?)
				""", UUID.randomUUID().toString(), deviceId.toString(), capabilityKey, policyJson,
				Timestamp.from(now), Timestamp.from(now));
		}
		else {
			jdbc.update("""
				UPDATE device_capability_policies SET parameter_policy = ?, updated_at = ?
				WHERE device_id = ? AND capability_key = ?
				""", policyJson, Timestamp.from(now), deviceId.toString(), capabilityKey);
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("capabilityKey", capabilityKey);
		details.put("capabilityVersion", version);
		details.put("inputLimits", normalized);
		audit.log("user", principal == null ? null : principal.id().toString(),
			"capability.input_limit.updated", "device", deviceId.toString(), details, null);
		return describe(deviceId, capabilityKey);
	}

	private List<InputFieldView> inputFields(Map<String, Object> manifest,
			Map<String, Object> parameterPolicy, Map<String, Object> payload) {
		Map<String, List<String>> dynamic = candidateMap(manifest, payload);
		List<InputFieldView> result = new ArrayList<>();
		for (CapabilityFieldCatalog.Field field : CapabilityFieldCatalog.inputFields(manifest)) {
			List<String> candidates = dynamic.getOrDefault(field.key(), field.candidates());
			List<String> denied = new ArrayList<>();
			if (parameterPolicy != null && parameterPolicy.get(field.key()) instanceof Map<?, ?> rule
					&& rule.get("deny") instanceof List<?> values) {
				for (Object value : values) {
					denied.add(String.valueOf(value));
				}
			}
			result.add(new InputFieldView(field.key(), field.label(), field.type(), field.required(),
				candidates, denied, field.restrictable(), field.description()));
		}
		return result;
	}

	private List<OutputFieldView> outputFields(Map<String, Object> manifest,
			CapabilityResultConfigService.ResultDetails details, CapabilityResultConfigSpec.Spec spec) {
		String filterableKey = spec == null ? null : firstSegment(spec.itemsPath());
		List<OutputFieldView> result = new ArrayList<>();
		for (CapabilityFieldCatalog.Field field : CapabilityFieldCatalog.outputFields(manifest)) {
			boolean filterable = field.key().equals(filterableKey);
			result.add(new OutputFieldView(field.key(), field.label(), field.type(), filterable,
				filterable && details != null ? details.options() : List.of(), field.description()));
		}
		return result;
	}

	private List<String> invalidRules(Map<String, Object> manifest, Map<String, Object> policy) {
		if (policy == null) {
			return List.of();
		}
		java.util.Set<String> allowed = CapabilityFieldCatalog.restrictableInputFields(manifest);
		return policy.keySet().stream().filter(key -> !allowed.contains(key)).sorted().toList();
	}

	private Map<String, List<String>> candidateMap(Map<String, Object> manifest,
			Map<String, Object> payload) {
		Map<String, List<String>> candidates = new LinkedHashMap<>();
		for (CapabilityFieldCatalog.Field field : CapabilityFieldCatalog.inputFields(manifest)) {
			if (!field.candidates().isEmpty()) {
				candidates.put(field.key(), new ArrayList<>(field.candidates()));
			}
		}
		Object raw = manifest == null ? null : manifest.get("inputCandidates");
		if (raw instanceof Map<?, ?> dynamicConfig && payload != null) {
			JsonElement tree = gson.toJsonTree(payload);
			for (Map.Entry<?, ?> entry : dynamicConfig.entrySet()) {
				String key = String.valueOf(entry.getKey());
				if (!(entry.getValue() instanceof Map<?, ?> config)) {
					continue;
				}
				Object resultPathValue = config.get("resultPath");
				if (resultPathValue == null) {
					continue;
				}
				String resultPath = String.valueOf(resultPathValue);
				String valueField = config.get("valueField") == null ? key
					: String.valueOf(config.get("valueField"));
				List<String> values = new ArrayList<>();
				JsonElement element = CapabilityResultConfigSpec.getPath(tree, resultPath);
				if (element != null && element.isJsonArray()) {
					for (JsonElement item : element.getAsJsonArray()) {
						if (item.isJsonObject()) {
							String value = CapabilityResultConfigSpec.value(item.getAsJsonObject(),
								valueField);
							if (value != null && !value.isBlank() && !values.contains(value)) {
								values.add(value);
							}
						}
						else if (item.isJsonPrimitive()) {
							String value = item.getAsString();
							if (!values.contains(value)) {
								values.add(value);
							}
						}
					}
				}
				if (!values.isEmpty()) {
					candidates.put(key, values);
				}
			}
		}
		return candidates;
	}

	private Map<String, Object> existingParameterPolicy(UUID deviceId, String capabilityKey) {
		List<String> rows = jdbc.query("""
			SELECT parameter_policy FROM device_capability_policies
			WHERE device_id = ? AND capability_key = ?
			""", (rs, rowNum) -> rs.getString("parameter_policy"), deviceId.toString(), capabilityKey);
		if (rows.isEmpty() || rows.getFirst() == null) {
			return new LinkedHashMap<>();
		}
		Map<String, Object> parsed = gson.fromJson(rows.getFirst(),
			new TypeToken<Map<String, Object>>() { }.getType());
		return parsed == null ? new LinkedHashMap<>() : new LinkedHashMap<>(parsed);
	}

	private List<String> validateValues(String field, List<String> values, List<String> candidates) {
		if (candidates.isEmpty()) {
			throw ApiException.conflict("limit_requires_candidates",
				"字段 " + field + " 还没有候选值，请先成功执行一次能力查询");
		}
		LinkedHashSet<String> checked = new LinkedHashSet<>();
		for (String value : values) {
			if (value == null || value.isBlank() || !candidates.contains(value)) {
				throw ApiException.badRequest("invalid_input_limit",
					"字段 " + field + " 的候选值不存在: " + value);
			}
			checked.add(value);
		}
		if (checked.size() > 256) {
			throw ApiException.badRequest("too_many_input_limits", "单个字段的输入限制过多");
		}
		return checked.stream().sorted().toList();
	}

	private Map<String, Object> payload(Map<String, Object> raw) {
		if (raw == null) {
			return null;
		}
		Object data = raw.get("data");
		if (data instanceof Map<?, ?> && raw.containsKey("stdout") && raw.containsKey("exit_code")) {
			return gson.fromJson(gson.toJsonTree(data),
				new TypeToken<Map<String, Object>>() { }.getType());
		}
		return raw;
	}

	private String firstSegment(String path) {
		if (path == null || path.isBlank()) {
			return null;
		}
		int index = path.indexOf('.');
		return index < 0 ? path : path.substring(0, index);
	}
}
