package dev.dom.server.capability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonObject;
import dev.dom.server.capability.CapabilityPolicyResolver.PolicyRow;
import org.junit.jupiter.api.Test;

class CapabilityPolicyResolverTests {

	@Test
	void allowUnionDenyWinsAndUnsetDoesNothing() {
		Map<String, JsonObject> effective = CapabilityPolicyResolver.resolve(List.of(
			new PolicyRow("service.status", "allow", null),
			new PolicyRow("service.status", "deny", null),
			new PolicyRow("service.control", "allow", null),
			new PolicyRow("custom.host", "allow", null),
			new PolicyRow("custom.host", "allow", null)));

		assertEquals(Set.of("service.control", "custom.host"), effective.keySet());
		assertFalse(effective.containsKey("service.status"));
	}

	@Test
	void mergesParameterAllowAndDenyUnions() {
		Map<String, JsonObject> effective = CapabilityPolicyResolver.resolve(List.of(
			new PolicyRow("service.status", "allow",
				"{\"services\":{\"allow\":[\"sshd\",\"nginx\"]}}"),
			new PolicyRow("service.status", "allow",
				"{\"services\":{\"allow\":[\"docker\"],\"deny\":[\"nginx\"]}}")));

		JsonObject services = effective.get("service.status").getAsJsonObject("services");
		assertTrue(services.getAsJsonArray("allow").toString().contains("sshd"));
		assertTrue(services.getAsJsonArray("allow").toString().contains("nginx"));
		assertTrue(services.getAsJsonArray("allow").toString().contains("docker"));
		assertTrue(services.getAsJsonArray("deny").toString().contains("nginx"));
	}
}
