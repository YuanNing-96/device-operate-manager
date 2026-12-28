package dev.dom.server.capability;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class CapabilitySandboxTests {

	@Test
	void readOnlyCapabilityDefaultsToSandbox() {
		Map<String, Object> manifest = new LinkedHashMap<>();
		assertTrue(CapabilitySandbox.normalize(false, manifest));
		assertTrue((Boolean) manifest.get(CapabilitySandbox.FIELD));
	}

	@Test
	void readOnlyCapabilityCanOptOut() {
		Map<String, Object> manifest = new LinkedHashMap<>();
		manifest.put(CapabilitySandbox.FIELD, false);
		assertFalse(CapabilitySandbox.normalize(false, manifest));
		assertFalse((Boolean) manifest.get(CapabilitySandbox.FIELD));
	}

	@Test
	void writeCapabilityForcesSandboxOff() {
		Map<String, Object> manifest = new LinkedHashMap<>();
		assertFalse(CapabilitySandbox.normalize(true, manifest));
		assertFalse((Boolean) manifest.get(CapabilitySandbox.FIELD));
	}

	@Test
	void writeCapabilityCannotRequestSandbox() {
		Map<String, Object> manifest = new LinkedHashMap<>();
		manifest.put(CapabilitySandbox.FIELD, true);
		assertThrows(IllegalArgumentException.class,
			() -> CapabilitySandbox.normalize(true, manifest));
	}

	@Test
	void rejectsNonBooleanSandbox() {
		Map<String, Object> manifest = new LinkedHashMap<>();
		manifest.put(CapabilitySandbox.FIELD, "yes");
		assertThrows(IllegalArgumentException.class,
			() -> CapabilitySandbox.normalize(false, manifest));
	}

	@Test
	void legacyVersionsUseHistoricalDefaults() {
		assertTrue(CapabilitySandbox.isSandboxed(false, Map.of()));
		assertFalse(CapabilitySandbox.isSandboxed(true, Map.of()));
		assertTrue(CapabilitySandbox.isSandboxed(false, Map.of(CapabilitySandbox.FIELD, true)));
		assertFalse(CapabilitySandbox.isSandboxed(false, Map.of(CapabilitySandbox.FIELD, false)));
	}
}
