package dev.dom.server.capability;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import dev.dom.server.common.ApiException;
import org.junit.jupiter.api.Test;

class CapabilityInputSchemaTests {

	private final Map<String, Object> manifest = Map.of("inputSchema", Map.of(
		"type", "object",
		"properties", Map.of(
			"service", Map.of("type", "string", "pattern", "^[A-Za-z0-9][A-Za-z0-9_.@-]*$"),
			"action", Map.of("type", "string", "enum", List.of("start", "stop", "restart")),
			"services", Map.of("type", "array", "items", Map.of("type", "string"),
				"minItems", 1, "maxItems", 2)),
		"required", List.of("service", "action"),
		"additionalProperties", false));

	@Test
	void acceptsValidObject() {
		assertDoesNotThrow(() -> CapabilityInputSchema.validate(manifest,
			Map.of("service", "sshd", "action", "restart")));
		assertDoesNotThrow(() -> CapabilityInputSchema.validate(
			Map.of("inputSchema", Map.of("type", "object", "properties",
				Map.of("services", Map.of("type", "array")))),
			Map.of("services", List.of("sshd", "nginx"))));
	}

	@Test
	void rejectsMissingOrUnknownFields() {
		assertThrows(ApiException.class, () -> CapabilityInputSchema.validate(manifest,
			Map.of("service", "sshd")));
		assertThrows(ApiException.class, () -> CapabilityInputSchema.validate(manifest,
			Map.of("service", "sshd", "action", "restart", "extra", "x")));
	}

	@Test
	void rejectsInvalidEnumPatternAndArrayCardinality() {
		assertThrows(ApiException.class, () -> CapabilityInputSchema.validate(manifest,
			Map.of("service", "sshd", "action", "reload")));
		assertThrows(ApiException.class, () -> CapabilityInputSchema.validate(manifest,
			Map.of("service", "-bad", "action", "restart")));
		Map<String, Object> manifestWithServices = Map.of("inputSchema", Map.of(
			"type", "object",
			"properties", Map.of("services", Map.of("type", "array", "items",
				Map.of("type", "string"), "minItems", 1, "maxItems", 2)),
			"required", List.of("services"),
			"additionalProperties", false));
		assertThrows(ApiException.class, () -> CapabilityInputSchema.validate(manifestWithServices,
			Map.of("services", List.of())));
		assertThrows(ApiException.class, () -> CapabilityInputSchema.validate(manifestWithServices,
			Map.of("services", List.of("a", "b", "c"))));
		assertThrows(ApiException.class, () -> CapabilityInputSchema.validate(manifestWithServices,
			Map.of("services", List.of("sshd", 3))));
	}
}
