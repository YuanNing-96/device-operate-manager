package dev.dom.server.capability;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the field metadata used by the admin UI and by per-device input
 * restrictions. The capability manifest remains the source of truth; the
 * admin UI never invents fields or candidate values.
 */
public final class CapabilityFieldCatalog {

	public static final String TYPE_TEXT = "text";
	public static final String TYPE_NUMBER = "number";
	public static final String TYPE_BOOLEAN = "boolean";
	public static final String TYPE_SINGLE = "single";
	public static final String TYPE_MULTI = "multi";
	public static final String TYPE_BINARY = "binary";
	public static final String TYPE_TIME = "time";
	public static final String TYPE_OBJECT = "object";
	public static final String TYPE_LIST = "list";
	public static final String TYPE_OTHER = "other";

	private CapabilityFieldCatalog() {
	}

	public record Field(
		String key,
		String label,
		String type,
		boolean required,
		List<String> candidates,
		boolean restrictable,
		boolean filterable,
		String description) {
	}

	public static List<Field> inputFields(Map<String, Object> manifest) {
		Map<String, Object> schema = object(manifest == null ? null : manifest.get("inputSchema"));
		Map<String, Object> properties = object(schema.get("properties"));
		Set<String> required = strings(schema.get("required"));
		Map<String, Object> inputCandidates = object(manifest == null ? null : manifest.get("inputCandidates"));
		List<Field> fields = new ArrayList<>();
		for (Map.Entry<String, Object> entry : properties.entrySet()) {
			Map<String, Object> property = object(entry.getValue());
			String type = fieldType(property, inputCandidates.containsKey(entry.getKey()));
			List<String> candidates = candidateValues(property, entry.getKey(), inputCandidates);
			boolean restrictable = (TYPE_SINGLE.equals(type) || TYPE_MULTI.equals(type))
				&& (!candidates.isEmpty() || inputCandidates.containsKey(entry.getKey()));
			fields.add(new Field(entry.getKey(), label(property, entry.getKey()), type,
				required.contains(entry.getKey()), candidates, restrictable, false,
				description(property)));
		}
		return fields;
	}

	public static List<Field> outputFields(Map<String, Object> manifest) {
		Map<String, Object> schema = object(manifest == null ? null : manifest.get("outputSchema"));
		Map<String, Object> properties = object(schema.get("properties"));
		CapabilityResultConfigSpec.Spec spec = null;
		try {
			spec = CapabilityResultConfigSpec.fromManifest(manifest);
		}
		catch (IllegalArgumentException ignored) {
			// Publishing validates this; older rows may still be displayed read-only.
		}
		List<Field> fields = new ArrayList<>();
		for (Map.Entry<String, Object> entry : properties.entrySet()) {
			Map<String, Object> property = object(entry.getValue());
			String filterableField = spec == null ? null : firstSegment(spec.itemsPath());
			boolean filterable = filterableField != null && filterableField.equals(entry.getKey());
			fields.add(new Field(entry.getKey(), label(property, entry.getKey()),
				fieldType(property, false), false, List.of(), false, filterable,
				description(property)));
		}
		return fields;
	}

	public static Set<String> restrictableInputFields(Map<String, Object> manifest) {
		Set<String> keys = new LinkedHashSet<>();
		for (Field field : inputFields(manifest)) {
			if (field.restrictable()) {
				keys.add(field.key());
			}
		}
		return keys;
	}

	public static Map<String, List<String>> inputCandidates(Map<String, Object> manifest) {
		Map<String, List<String>> candidates = new LinkedHashMap<>();
		for (Field field : inputFields(manifest)) {
			if (!field.candidates().isEmpty()) {
				candidates.put(field.key(), field.candidates());
			}
		}
		return candidates;
	}

	public static String fieldType(Map<String, Object> property) {
		return fieldType(property, false);
	}

	public static String fieldType(Map<String, Object> property, boolean hasResultCandidates) {
		if (property == null) {
			return TYPE_OTHER;
		}
		Object typeValue = property.get("type");
		String type = typeValue == null ? "" : String.valueOf(typeValue);
		Object format = property.get("format");
		Object encoding = property.get("contentEncoding");
		if ("string".equals(type) && "date-time".equals(String.valueOf(format))) {
			return TYPE_TIME;
		}
		if ("string".equals(type) && ("base64".equals(String.valueOf(encoding))
				|| "binary".equals(String.valueOf(format)))) {
			return TYPE_BINARY;
		}
		if ("boolean".equals(type)) {
			return TYPE_BOOLEAN;
		}
		if (("number".equals(type) || "integer".equals(type))) {
			return TYPE_NUMBER;
		}
		if ("object".equals(type)) {
			return TYPE_OBJECT;
		}
		if ("array".equals(type)) {
			Object items = property.get("items");
			if (items instanceof Map<?, ?> itemSchema && itemSchema.get("enum") instanceof List<?>) {
				return TYPE_MULTI;
			}
			return hasResultCandidates ? TYPE_MULTI : TYPE_LIST;
		}
		if ("string".equals(type) && property.get("enum") instanceof List<?>) {
			return TYPE_SINGLE;
		}
		if (type.isEmpty() && property.get("enum") instanceof List<?>) {
			return TYPE_SINGLE;
		}
		if ("string".equals(type)) {
			return TYPE_TEXT;
		}
		return TYPE_OTHER;
	}

	public static List<String> candidates(Map<String, Object> property) {
		List<String> values = new ArrayList<>();
		if (property == null) {
			return values;
		}
		if (property.get("enum") instanceof List<?> direct) {
			for (Object value : direct) {
				addCandidate(values, value);
			}
			return values;
		}
		if (property.get("items") instanceof Map<?, ?> items && items.get("enum") instanceof List<?> nested) {
			for (Object value : nested) {
				addCandidate(values, value);
			}
		}
		return values;
	}

	private static List<String> candidateValues(Map<String, Object> property, String fieldKey,
			Map<String, Object> inputCandidates) {
		List<String> candidates = candidates(property);
		if (!candidates.isEmpty()) {
			return candidates;
		}
		Object declared = inputCandidates.get(fieldKey);
		if (declared instanceof Map<?, ?> config && config.get("candidates") instanceof List<?> values) {
			for (Object value : values) {
				addCandidate(candidates, value);
			}
		}
		return candidates;
	}

	private static void addCandidate(List<String> values, Object value) {
		if (value == null) {
			return;
		}
		String text = String.valueOf(value);
		if (!text.isBlank() && !values.contains(text)) {
			values.add(text);
		}
	}

	private static String label(Map<String, Object> property, String fallback) {
		Object title = property == null ? null : property.get("title");
		if (title == null || String.valueOf(title).isBlank()) {
			return fallback;
		}
		return String.valueOf(title);
	}

	private static String description(Map<String, Object> property) {
		Object value = property == null ? null : property.get("description");
		return value == null ? null : String.valueOf(value);
	}

	private static String firstSegment(String path) {
		if (path == null || path.isBlank()) {
			return null;
		}
		int index = path.indexOf('.');
		return index < 0 ? path : path.substring(0, index);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> object(Object value) {
		if (!(value instanceof Map<?, ?> map)) {
			return Map.of();
		}
		Map<String, Object> result = new LinkedHashMap<>();
		for (Map.Entry<?, ?> entry : map.entrySet()) {
			result.put(String.valueOf(entry.getKey()), entry.getValue());
		}
		return result;
	}

	private static Set<String> strings(Object value) {
		Set<String> result = new LinkedHashSet<>();
		if (value instanceof List<?> list) {
			for (Object item : list) {
				if (item != null) {
					result.add(String.valueOf(item));
				}
			}
		}
		return result;
	}
}
