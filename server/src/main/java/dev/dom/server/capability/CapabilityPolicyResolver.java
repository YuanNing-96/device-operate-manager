package dev.dom.server.capability;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Server-side policy evaluation.
 *
 * <p>A capability is effective when at least one allow row exists and no deny row
 * exists. Deny therefore wins over allow. Parameter policies from allow rows are
 * merged as allow/deny unions; an absent allow list means "use the capability
 * schema default".</p>
 */
public final class CapabilityPolicyResolver {

	private CapabilityPolicyResolver() {
	}

	public record PolicyRow(String capabilityKey, String effect, String parameterPolicyJson) {
	}

	public static Map<String, JsonObject> resolve(List<PolicyRow> rows) {
		Map<String, Boolean> allowed = new HashMap<>();
		Set<String> denied = new HashSet<>();
		Map<String, List<JsonObject>> parameterPolicies = new HashMap<>();

		for (PolicyRow row : rows) {
			if (row == null || row.capabilityKey() == null) {
				continue;
			}
			String key = row.capabilityKey();
			if ("deny".equals(row.effect())) {
				denied.add(key);
				continue;
			}
			if (!"allow".equals(row.effect())) {
				continue;
			}
			allowed.put(key, true);
			if (row.parameterPolicyJson() != null && !row.parameterPolicyJson().isBlank()) {
				JsonElement parsed = JsonParser.parseString(row.parameterPolicyJson());
				if (parsed.isJsonObject()) {
					parameterPolicies.computeIfAbsent(key, ignored -> new ArrayList<>())
						.add(parsed.getAsJsonObject());
				}
			}
		}

		Map<String, JsonObject> effective = new TreeMap<>();
		for (String key : allowed.keySet()) {
			if (denied.contains(key)) {
				continue;
			}
			effective.put(key, mergeParameterPolicies(parameterPolicies.getOrDefault(key, List.of())));
		}
		return effective;
	}

	private static JsonObject mergeParameterPolicies(List<JsonObject> policies) {
		Map<String, JsonObject> merged = new LinkedHashMap<>();
		for (JsonObject policy : policies) {
			for (Map.Entry<String, JsonElement> entry : policy.entrySet()) {
				if (!entry.getValue().isJsonObject()) {
					continue;
				}
				JsonObject source = entry.getValue().getAsJsonObject();
				JsonObject target = merged.computeIfAbsent(entry.getKey(), ignored -> new JsonObject());
				for (String field : List.of("allow", "deny")) {
					JsonElement value = source.get(field);
					if (value == null || !value.isJsonArray()) {
						continue;
					}
					JsonArray targetArray = target.has(field) && target.get(field).isJsonArray()
						? target.getAsJsonArray(field)
						: new JsonArray();
					Set<String> existing = new HashSet<>();
					for (JsonElement item : targetArray) {
						existing.add(item.toString());
					}
					for (JsonElement item : value.getAsJsonArray()) {
						if (existing.add(item.toString())) {
							targetArray.add(item);
						}
					}
					target.add(field, targetArray);
				}
			}
		}
		JsonObject result = new JsonObject();
		merged.forEach(result::add);
		return result;
	}
}
