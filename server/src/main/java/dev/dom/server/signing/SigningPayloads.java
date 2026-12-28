package dev.dom.server.signing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Stable, line-oriented signing payloads. The device parses the same lines,
 * so the format is intentionally plain ASCII with one value per line.
 */
public final class SigningPayloads {

	public static final String PACKAGE_FORMAT = "dom.capability-package.v1";
	public static final String PACKAGE_FILES_FORMAT = "dom.package-files.v1";
	public static final String PERMIT_FORMAT = "dom.operation-permit.v1";
	public static final String AGENT_UPDATE_FORMAT = "dom.agent-update.v1";

	private SigningPayloads() {
	}

	public record PackageFileEntry(String path, String sha512, long size, boolean executable) {
	}

	public static String fileListing(List<PackageFileEntry> files) {
		List<PackageFileEntry> sorted = new ArrayList<>(files == null ? List.of() : files);
		sorted.sort(Comparator.comparing(PackageFileEntry::path));
		StringBuilder builder = new StringBuilder(PACKAGE_FILES_FORMAT).append('\n');
		for (PackageFileEntry file : sorted) {
			builder.append(file.path())
				.append('\t').append(file.sha512().toLowerCase())
				.append('\t').append(file.size())
				.append('\t').append(file.executable() ? '1' : '0')
				.append('\n');
		}
		return builder.toString();
	}

	public static String packagePayload(String keyId, String capabilityKey, String version,
			String source, String queryMode, boolean mutatesState, boolean requiresSudo,
			String manifestSha512, String packageSha512) {
		return new StringBuilder(PACKAGE_FORMAT).append('\n')
			.append("keyId=").append(keyId).append('\n')
			.append("key=").append(capabilityKey).append('\n')
			.append("version=").append(version).append('\n')
			.append("source=").append(source).append('\n')
			.append("queryMode=").append(queryMode).append('\n')
			.append("mutatesState=").append(mutatesState).append('\n')
			.append("requiresSudo=").append(requiresSudo).append('\n')
			.append("manifestSha512=").append(manifestSha512).append('\n')
			.append("packageSha512=").append(packageSha512).append('\n')
			.toString();
	}

	public static String permitPayload(String keyId, String permitId, String operationId,
			String deviceId, String capabilityKey, String capabilityVersion, String paramsSha512,
			Instant expiresAt) {
		return new StringBuilder(PERMIT_FORMAT).append('\n')
			.append("keyId=").append(keyId).append('\n')
			.append("permitId=").append(permitId).append('\n')
			.append("operationId=").append(operationId).append('\n')
			.append("deviceId=").append(deviceId).append('\n')
			.append("capabilityKey=").append(capabilityKey).append('\n')
			.append("capabilityVersion=").append(capabilityVersion).append('\n')
			.append("paramsSha512=").append(paramsSha512).append('\n')
			.append("expiresAt=").append(expiresAt).append('\n')
			.toString();
	}

	public static String agentUpdatePayload(String keyId, String version, String packageSha512) {
		return new StringBuilder(AGENT_UPDATE_FORMAT).append('\n')
			.append("keyId=").append(keyId).append('\n')
			.append("version=").append(version).append('\n')
			.append("packageSha512=").append(packageSha512).append('\n')
			.toString();
	}
}
