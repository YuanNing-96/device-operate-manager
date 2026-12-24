package dev.dom.server.capability;

import java.util.Map;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Optional capability manifest metadata describing an admin-configurable
 * result. Only {@code multi_select} with blacklist semantics is supported
 * today; the type is kept as data so more result config types can be added
 * without changing the storage model.
 */
public final class CapabilityResultConfigSpec {

	public static final String MULTI_SELECT = "multi_select";
	private static final Pattern PATH = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*");
	private static final Gson GSON = new Gson();

	private CapabilityResultConfigSpec() {
	}

	public record Spec(
		String type,
		String mode,
		String label,
		String itemsPath,
		String valueField,
		String labelField,
		String includeField,
		JsonElement includeValue) {

		public boolean multiSelect() {
			return MULTI_SELECT.equals(type);
		}
	}

	public static Spec fromManifest(Map<String, Object> manifest) {
		if (manifest == null || !manifest.containsKey("resultConfig") || manifest.get("resultConfig") == null) {
			return null;
		}
		Object raw = manifest.get("resultConfig");
		if (!(raw instanceof Map<?, ?> config)) {
			throw new IllegalArgumentException("resultConfig must be an object");
		}
		String type = requiredString(config, "type");
		if (!MULTI_SELECT.equals(type)) {
			throw new IllegalArgumentException("unsupported resultConfig type: " + type);
		}
		String mode = config.get("mode") == null ? "blacklist" : String.valueOf(config.get("mode"));
		if (!"blacklist".equals(mode)) {
			throw new IllegalArgumentException("multi_select only supports blacklist mode");
		}
		String label = optionalString(config, "label", "结果配置");
		if (label.isBlank() || label.length() > 128) {
			throw new IllegalArgumentException("resultConfig label must be 1-128 characters");
		}
		String itemsPath = path(config, "itemsPath");
		String valueField = path(config, "valueField");
		String labelField = config.get("labelField") == null ? valueField : path(config, "labelField");
		String includeField = null;
		JsonElement includeValue = null;
		if (config.get("includeWhen") != null) {
			if (!(config.get("includeWhen") instanceof Map<?, ?> includeWhen)) {
				throw new IllegalArgumentException("resultConfig includeWhen must be an object");
			}
			includeField = path(includeWhen, "field");
			if (!includeWhen.containsKey("equals")) {
				throw new IllegalArgumentException("resultConfig includeWhen requires equals");
			}
			includeValue = GSON.toJsonTree(includeWhen.get("equals"));
		}
		return new Spec(type, mode, label, itemsPath, valueField, labelField, includeField, includeValue);
	}

	public static JsonArray items(JsonObject result, Spec spec) {
		JsonElement element = getPath(result, spec.itemsPath());
		return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
	}

	public static boolean selectable(JsonObject item, Spec spec) {
		if (spec.includeField() == null) {
			return true;
		}
		JsonElement value = getPath(item, spec.includeField());
		return value != null && value.equals(spec.includeValue());
	}

	public static String value(JsonObject item, String path) {
		JsonElement value = getPath(item, path);
		if (value == null || !value.isJsonPrimitive()) {
			return null;
		}
		return value.getAsString();
	}

	public static JsonElement getPath(JsonElement root, String path) {
		JsonElement current = root;
		for (String segment : path.split("\\.")) {
			if (current == null || !current.isJsonObject()) {
				return null;
			}
			current = current.getAsJsonObject().get(segment);
		}
		return current;
	}

	private static String requiredString(Map<?, ?> object, String field) {
		Object value = object.get(field);
		if (value == null || String.valueOf(value).isBlank()) {
			throw new IllegalArgumentException("resultConfig missing " + field);
		}
		return String.valueOf(value);
	}

	private static String optionalString(Map<?, ?> object, String field, String fallback) {
		Object value = object.get(field);
		return value == null ? fallback : String.valueOf(value);
	}

	private static String path(Map<?, ?> object, String field) {
		String value = requiredString(object, field);
		if (!PATH.matcher(value).matches()) {
			throw new IllegalArgumentException("resultConfig " + field + " is not a safe field path");
		}
		return value;
	}
}
