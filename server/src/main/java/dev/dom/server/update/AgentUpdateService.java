package dev.dom.server.update;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import dev.dom.server.agent.AgentConnectionRegistry;
import dev.dom.server.audit.AuditService;
import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.common.ApiException;
import dev.dom.server.common.Versions;
import dev.dom.server.config.DomProperties;
import dev.dom.server.signing.CanonicalJson;
import dev.dom.server.signing.SigningPayloads;
import dev.dom.server.signing.SigningService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AgentUpdateService {

	private static final Pattern VERSION_PATTERN = Pattern.compile("[0-9A-Za-z][0-9A-Za-z._-]{0,63}");
	private static final int MAX_PACKAGE_BYTES = 16 * 1024 * 1024;

	private final JdbcTemplate jdbc;
	private final Gson gson;
	private final AuditService audit;
	private final SigningService signingService;
	private final AgentConnectionRegistry registry;
	private final DomProperties properties;

	public AgentUpdateService(JdbcTemplate jdbc, Gson gson, AuditService audit,
			SigningService signingService, AgentConnectionRegistry registry, DomProperties properties) {
		this.jdbc = jdbc;
		this.gson = gson;
		this.audit = audit;
		this.signingService = signingService;
		this.registry = registry;
		this.properties = properties;
	}

	public record PackageView(UUID id, String version, String filename, long sizeBytes, String sha512,
			String signature, String signingKeyId, String notes, Instant createdAt) {
	}

	public record DeliveryView(UUID id, UUID deviceId, String deviceName, String currentVersion,
			String targetVersion, String status, String error, Instant createdAt, Instant updatedAt) {
	}

	public record PackageContent(String filename, byte[] content) {
	}

	public record PackageList(List<PackageView> packages, List<DeliveryView> deliveries) {
	}

	@Transactional
	public PackageView upload(MultipartFile file, String version, String notes, AuthPrincipal principal) {
		if (file == null || file.isEmpty()) {
			throw ApiException.badRequest("empty_agent_update", "更新包不能为空");
		}
		if (file.getSize() > MAX_PACKAGE_BYTES) {
			throw ApiException.badRequest("agent_update_too_large", "Agent 更新包不能超过 16 MiB");
		}
		String normalizedVersion = version == null ? "" : version.trim();
		if (!VERSION_PATTERN.matcher(normalizedVersion).matches()) {
			throw ApiException.badRequest("invalid_agent_version", "Agent 版本格式不正确");
		}
		try {
			byte[] content = file.getBytes();
			String latestVersion = latestVersion();
			if (latestVersion != null && Versions.compare(normalizedVersion, latestVersion) <= 0) {
				throw ApiException.conflict("agent_update_not_newer",
					"新版本号必须大于当前最新更新包 " + latestVersion);
			}
			String sha512 = CanonicalJson.sha512Hex(content);
			String signedPayload = SigningPayloads.agentUpdatePayload(signingService.keyId(),
				normalizedVersion, sha512);
			String signature = signingService.sign(signedPayload.getBytes(StandardCharsets.UTF_8));
			UUID id = UUID.randomUUID();
			Instant now = Instant.now();
			String filename = file.getOriginalFilename() == null ? "agent-update.tar.gz"
				: file.getOriginalFilename();
			filename = filename.replace('\\', '/');
			filename = filename.substring(filename.lastIndexOf('/') + 1)
				.replaceAll("[^A-Za-z0-9._-]", "_");
			if (filename.isBlank()) {
				filename = "agent-update.tar.gz";
			}
			jdbc.update("""
				INSERT INTO agent_update_packages(id, version, filename, size_bytes, sha512,
					signature, signing_key_id, notes, content, uploaded_by, created_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				""", id.toString(), normalizedVersion, filename, content.length, sha512,
				signature, signingService.keyId(), notes, content,
				principal == null ? null : principal.id().toString(), Timestamp.from(now));
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("version", normalizedVersion);
			details.put("sizeBytes", content.length);
			details.put("sha512", sha512);
			details.put("signingKeyId", signingService.keyId());
			audit.log("user", principal == null ? null : principal.id().toString(),
				"agent_update.uploaded", "agent_update", id.toString(), details, null);
			return new PackageView(id, normalizedVersion, filename, content.length, sha512,
				signature, signingService.keyId(), notes, now);
		}
		catch (java.io.IOException ex) {
			throw ApiException.badRequest("invalid_agent_update", "无法读取 Agent 更新包");
		}
	}

	@Transactional(readOnly = true)
	public PackageList list() {
		List<PackageView> packages = jdbc.query("""
			SELECT id, version, filename, size_bytes, sha512, signature, signing_key_id, notes, created_at
			FROM agent_update_packages ORDER BY created_at DESC
			""", (rs, rowNum) -> new PackageView(UUID.fromString(rs.getString("id")),
			rs.getString("version"), rs.getString("filename"), rs.getLong("size_bytes"),
			rs.getString("sha512"), rs.getString("signature"), rs.getString("signing_key_id"),
			rs.getString("notes"), rs.getTimestamp("created_at").toInstant()));
		List<DeliveryView> deliveries = jdbc.query("""
			SELECT d.id, d.device_id, v.name AS device_name, d.current_version, d.target_version,
			  d.status, d.error_text, d.created_at, d.updated_at
			FROM agent_update_deliveries d JOIN devices v ON v.id = d.device_id
			ORDER BY d.created_at DESC
			""", (rs, rowNum) -> new DeliveryView(UUID.fromString(rs.getString("id")),
			UUID.fromString(rs.getString("device_id")), rs.getString("device_name"),
			rs.getString("current_version"), rs.getString("target_version"), rs.getString("status"),
			rs.getString("error_text"), rs.getTimestamp("created_at").toInstant(),
			rs.getTimestamp("updated_at").toInstant()));
		return new PackageList(packages, deliveries);
	}

	@Transactional(readOnly = true)
	public PackageContent content(UUID packageId) {
		List<PackageContent> rows = jdbc.query(
			"SELECT filename, content FROM agent_update_packages WHERE id = ?",
			(rs, rowNum) -> new PackageContent(rs.getString("filename"), rs.getBytes("content")),
			packageId.toString());
		if (rows.isEmpty()) {
			throw ApiException.notFound("agent_update_not_found", "Agent 更新包不存在");
		}
		return rows.getFirst();
	}

	/**
	 * Called after each heartbeat. A delivery row is the durable record of a
	 * (device, current version, target version) combination; it is never
	 * recreated, so failed or unattended updates are not retried automatically.
	 */
	public void notifyIfNeeded(UUID deviceId) {
		LatestPackage latest = latestPackage();
		if (latest == null) {
			return;
		}
		List<String> versions = jdbc.query("SELECT agent_version FROM devices WHERE id = ?",
			(rs, rowNum) -> rs.getString("agent_version"), deviceId.toString());
		String currentVersion = versions.isEmpty() ? null : versions.getFirst();
		if (currentVersion == null || Versions.compare(currentVersion, latest.version()) >= 0) {
			return;
		}
		Integer existing = jdbc.queryForObject("""
			SELECT COUNT(*) FROM agent_update_deliveries
			WHERE device_id = ? AND current_version = ? AND target_version = ?
			""", Integer.class, deviceId.toString(), currentVersion, latest.version());
		if (existing != null && existing > 0) {
			return;
		}
		UUID deliveryId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO agent_update_deliveries(id, device_id, current_version, target_version,
				status, created_at, updated_at)
			VALUES (?, ?, ?, ?, 'notifying', ?, ?)
			""", deliveryId.toString(), deviceId.toString(), currentVersion, latest.version(),
			Timestamp.from(now), Timestamp.from(now));
		Map<String, Object> message = new LinkedHashMap<>();
		message.put("type", "agent_update");
		message.put("protocol_version", properties.getProtocolVersion());
		message.put("package_id", latest.id().toString());
		message.put("version", latest.version());
		message.put("package_url", "/api/agent/updates/" + latest.id() + "/download");
		message.put("package_sha512", latest.sha512());
		message.put("package_signature", latest.signature());
		message.put("signing_key_id", latest.signingKeyId());
		boolean sent = registry.send(deviceId, gson.toJson(message));
		jdbc.update("""
			UPDATE agent_update_deliveries SET status = ?, error_text = ?, updated_at = ?
			WHERE id = ?
			""", sent ? "notified" : "delivery_failed",
			sent ? null : "device websocket is not available", Timestamp.from(Instant.now()),
			deliveryId.toString());
	}

	public void handleResult(UUID deviceId, com.google.gson.JsonObject payload) {
		String version = primitive(payload, "version");
		String status = primitive(payload, "status");
		String error = primitive(payload, "error");
		if (version == null || status == null) {
			return;
		}
		Instant now = Instant.now();
		boolean success = "success".equals(status) || "succeeded".equals(status);
		List<String> ids = jdbc.query("""
			SELECT id FROM agent_update_deliveries
			WHERE device_id = ? AND target_version = ?
			ORDER BY created_at DESC LIMIT 1
			""", (rs, rowNum) -> rs.getString("id"), deviceId.toString(), version);
		if (ids.isEmpty()) {
			return;
		}
		jdbc.update("""
			UPDATE agent_update_deliveries SET status = ?, error_text = ?, updated_at = ?
			WHERE id = ?
			""", success ? "succeeded" : "failed", success ? null : error, Timestamp.from(now),
			ids.getFirst());
		jdbc.update("""
			UPDATE devices SET agent_update_status = ?, agent_update_version = ?,
			  agent_update_error = ?, agent_update_reported_at = ?, updated_at = ?
			WHERE id = ?
			""", success ? "succeeded" : "failed", version, success ? null : error,
			Timestamp.from(now), Timestamp.from(now), deviceId.toString());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("deviceId", deviceId.toString());
		details.put("version", version);
		details.put("status", success ? "succeeded" : "failed");
		if (!success && error != null) {
			details.put("error", error);
		}
		audit.log("system", null, success ? "agent_update.succeeded" : "agent_update.failed",
			"device", deviceId.toString(), details, null);
	}

	private String primitive(com.google.gson.JsonObject payload, String field) {
		return payload.has(field) && payload.get(field).isJsonPrimitive()
			? payload.get(field).getAsString() : null;
	}

	private LatestPackage latestPackage() {
		List<LatestPackage> rows = jdbc.query("""
			SELECT id, version, sha512, signature, signing_key_id
			FROM agent_update_packages ORDER BY created_at DESC LIMIT 1
			""", (rs, rowNum) -> new LatestPackage(UUID.fromString(rs.getString("id")),
			rs.getString("version"), rs.getString("sha512"), rs.getString("signature"),
			rs.getString("signing_key_id")));
		return rows.isEmpty() ? null : rows.getFirst();
	}

	private String latestVersion() {
		LatestPackage latest = latestPackage();
		return latest == null ? null : latest.version();
	}

	private record LatestPackage(UUID id, String version, String sha512, String signature,
			String signingKeyId) {
	}
}
