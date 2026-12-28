package dev.dom.server.capability;

import java.util.Map;

/**
 * Resolves the per-capability read-only sandbox policy stored in the signed
 * capability manifest.
 */
final class CapabilitySandbox {

	static final String FIELD = "sandbox";

	private CapabilitySandbox() {
	}

	/**
	 * Validates and normalizes a manifest for a new capability version.
	 * Always writes an explicit value so newly published packages are clear.
	 */
	static boolean normalize(boolean mutatesState, Map<String, Object> manifest) {
		Object raw = manifest.get(FIELD);
		if (raw != null && !(raw instanceof Boolean)) {
			throw new IllegalArgumentException("manifest.sandbox 必须是布尔值");
		}
		boolean sandbox = raw == null ? !mutatesState : (Boolean) raw;
		if (mutatesState && sandbox) {
			throw new IllegalArgumentException("写能力不能启用沙箱");
		}
		manifest.put(FIELD, sandbox);
		return sandbox;
	}

	/**
	 * Returns the effective sandbox policy for an already published version.
	 * Older versions without the field keep the historical behavior: read-only
	 * capabilities use the sandbox, write capabilities never do.
	 */
	static boolean isSandboxed(boolean mutatesState, Map<String, Object> manifest) {
		if (mutatesState) {
			return false;
		}
		Object raw = manifest == null ? null : manifest.get(FIELD);
		return raw == null || Boolean.TRUE.equals(raw);
	}
}
