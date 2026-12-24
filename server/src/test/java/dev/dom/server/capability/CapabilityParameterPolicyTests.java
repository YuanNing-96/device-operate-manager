package dev.dom.server.capability;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import dev.dom.server.common.ApiException;
import org.junit.jupiter.api.Test;

class CapabilityParameterPolicyTests {

	@Test
	void allowsValuesFromWhitelistAndRejectsDeniedValues() {
		Map<String, Object> policy = Map.of(
			"services", Map.of("allow", List.of("sshd", "nginx"), "deny", List.of("nginx")));
		assertDoesNotThrow(() -> CapabilityParameterPolicy.validate(policy,
			Map.of("services", List.of("sshd"))));
		assertThrows(ApiException.class, () -> CapabilityParameterPolicy.validate(policy,
			Map.of("services", List.of("nginx"))));
		assertThrows(ApiException.class, () -> CapabilityParameterPolicy.validate(policy,
			Map.of("services", List.of("docker"))));
	}

	@Test
	void absentAllowMeansSchemaDefaultButDenyStillApplies() {
		Map<String, Object> policy = Map.of("services", Map.of("deny", List.of("sshd")));
		assertDoesNotThrow(() -> CapabilityParameterPolicy.validate(policy,
			Map.of("services", List.of("nginx"))));
		assertThrows(ApiException.class, () -> CapabilityParameterPolicy.validate(policy,
			Map.of("services", List.of("sshd"))));
	}
}
