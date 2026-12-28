package dev.dom.server.capability;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import dev.dom.server.common.ApiException;

/**
 * Applies the effective parameter policy to a requested capability input.
 *
 * <p>The policy shape is {@code {"param": {"allow": [...], "deny": [...]}}}. If
 * an {@code allow} list is absent the capability schema is the fallback; if it
 * is present it is a whitelist. Deny always wins.</p>
 */
public final class CapabilityParameterPolicy {

	private static final Gson GSON = new Gson();

	private CapabilityParameterPolicy() {
	}

	public static void validate(Map<String, Object> policy, Map<String, Object> params) {
		validate(null, policy, params);
	}

	/**
	 * Applies only rules whose field still exists and is still a candidate-value
	 * field in the current capability version. A field removed or changed to a
	 * non-candidate type therefore makes its old rule inert.
	 */
	public static void validate(Map<String, Object> manifest, Map<String, Object> policy,
			Map<String, Object> params) {
		if (policy == null || policy.isEmpty() || params == null) {
			return;
		}
		java.util.Set<String> allowedFields = manifest == null ? null
			: CapabilityFieldCatalog.restrictableInputFields(manifest);
		if (manifest != null && allowedFields != null && allowedFields.isEmpty()
				&& !(manifest.get("inputSchema") instanceof Map<?, ?> schema
					&& schema.get("properties") instanceof Map<?, ?> properties
					&& !properties.isEmpty())) {
			// Capabilities without a declared field schema keep the legacy
			// opaque-policy behavior.
			allowedFields = null;
		}
		for (Map.Entry<String, Object> entry : policy.entrySet()) {
			if (allowedFields != null && !allowedFields.contains(entry.getKey())) {
				continue;
			}
			if (!(entry.getValue() instanceof Map<?, ?> rawRule) || !params.containsKey(entry.getKey())) {
				continue;
			}
			Map<?, ?> rule = rawRule;
			boolean hasAllow = rule.containsKey("allow");
			List<Object> allow = values(rule.get("allow"));
			List<Object> deny = values(rule.get("deny"));
			for (Object requested : values(params.get(entry.getKey()))) {
				if (contains(deny, requested)) {
					throw ApiException.forbidden("capability_parameter_denied",
						"参数 " + entry.getKey() + " 的值被禁用");
				}
				if (hasAllow && !contains(allow, requested)) {
					throw ApiException.forbidden("capability_parameter_not_allowed",
						"参数 " + entry.getKey() + " 的值不在允许范围内");
				}
			}
		}
	}

	private static List<Object> values(Object raw) {
		List<Object> values = new ArrayList<>();
		if (raw == null) {
			return values;
		}
		if (raw instanceof Collection<?> collection) {
			values.addAll(collection);
		} else {
			values.add(raw);
		}
		return values;
	}

	private static boolean contains(List<Object> allowed, Object value) {
		String expected = GSON.toJson(value);
		for (Object item : allowed) {
			if (GSON.toJson(item).equals(expected)) {
				return true;
			}
		}
		return false;
	}
}
