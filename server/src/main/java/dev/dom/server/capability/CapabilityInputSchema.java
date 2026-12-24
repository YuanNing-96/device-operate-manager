package dev.dom.server.capability;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import com.google.gson.Gson;
import dev.dom.server.common.ApiException;

/**
 * Minimal JSON-Schema-style validation for capability inputs.
 *
 * Only the keywords used by built-in capability manifests are implemented.
 * Parameter policies are applied separately; this validates the capability's
 * own input contract (type, required fields, enums, patterns and cardinality).
 */
public final class CapabilityInputSchema {

	private static final Gson GSON = new Gson();

	private CapabilityInputSchema() {
	}

	public static void validate(Map<String, Object> manifest, Map<String, Object> params) {
		if (manifest == null || !(manifest.get("inputSchema") instanceof Map<?, ?> schema)) {
			return;
		}
		validateValue(schema, params == null ? Map.of() : params, "input");
	}

	private static void validateValue(Map<?, ?> schema, Object value, String path) {
		Object typeValue = schema.get("type");
		if (typeValue != null) {
			List<String> types = typeValue instanceof Collection<?> collection
				? collection.stream().map(String::valueOf).toList()
				: List.of(String.valueOf(typeValue));
			boolean matched = types.stream().anyMatch(type -> matchesType(type, value));
			if (!matched) {
				throw invalid(path, "类型不符合能力输入 schema");
			}
		}
		Object enumValue = schema.get("enum");
		if (enumValue instanceof Collection<?> allowed) {
			String actual = GSON.toJson(value);
			boolean present = allowed.stream().anyMatch(item -> GSON.toJson(item).equals(actual));
			if (!present) {
				throw invalid(path, "值不在允许范围内");
			}
		}
		if (value instanceof Map<?, ?> object) {
			validateObject(schema, object, path);
		}
		else if (value instanceof Collection<?> array) {
			validateArray(schema, array, path);
		}
		else if (value instanceof String text) {
			validateString(schema, text, path);
		}
	}

	private static void validateObject(Map<?, ?> schema, Map<?, ?> object, String path) {
		Object requiredValue = schema.get("required");
		if (requiredValue instanceof Collection<?> required) {
			for (Object field : required) {
				if (!object.containsKey(String.valueOf(field))) {
					throw invalid(path, "缺少必填字段 " + field);
				}
			}
		}
		Map<?, ?> properties = schema.get("properties") instanceof Map<?, ?> map ? map : Map.of();
		for (Map.Entry<?, ?> entry : object.entrySet()) {
			String field = String.valueOf(entry.getKey());
			if (properties.containsKey(field)) {
				if (properties.get(field) instanceof Map<?, ?> child) {
					validateValue(child, entry.getValue(), path + "." + field);
				}
			}
			else if (schema.get("additionalProperties") instanceof Boolean allowed && !allowed) {
				throw invalid(path, "不允许字段 " + field);
			}
			else if (schema.get("additionalProperties") instanceof Map<?, ?> extraSchema) {
				validateValue(extraSchema, entry.getValue(), path + "." + field);
			}
		}
	}

	private static void validateArray(Map<?, ?> schema, Collection<?> array, String path) {
		if (schema.get("minItems") instanceof Number minimum && array.size() < minimum.longValue()) {
			throw invalid(path, "数组元素过少");
		}
		if (schema.get("maxItems") instanceof Number maximum && array.size() > maximum.longValue()) {
			throw invalid(path, "数组元素过多");
		}
		if (schema.get("items") instanceof Map<?, ?> itemSchema) {
			int index = 0;
			for (Object item : array) {
				validateValue(itemSchema, item, path + "[" + index + "]");
				index++;
			}
		}
	}

	private static void validateString(Map<?, ?> schema, String value, String path) {
		if (schema.get("minLength") instanceof Number minimum && value.length() < minimum.intValue()) {
			throw invalid(path, "字符串过短");
		}
		if (schema.get("maxLength") instanceof Number maximum && value.length() > maximum.intValue()) {
			throw invalid(path, "字符串过长");
		}
		if (schema.get("pattern") instanceof String patternText) {
			try {
				if (!Pattern.compile(patternText).matcher(value).find()) {
					throw invalid(path, "格式不符合能力输入 schema");
				}
			}
			catch (PatternSyntaxException ex) {
				throw new IllegalStateException("Invalid capability schema pattern: " + patternText, ex);
			}
		}
	}

	private static boolean matchesType(String type, Object value) {
		return switch (type) {
			case "object" -> value instanceof Map<?, ?>;
			case "array" -> value instanceof Collection<?>;
			case "string" -> value instanceof String;
			case "boolean" -> value instanceof Boolean;
			case "number" -> value instanceof Number;
			case "integer" -> value instanceof Number number
				&& number.doubleValue() == Math.rint(number.doubleValue())
				&& !Double.isInfinite(number.doubleValue());
			case "null" -> value == null;
			default -> true;
		};
	}

	private static ApiException invalid(String path, String message) {
		return ApiException.badRequest("capability_input_invalid", path + ": " + message);
	}
}
