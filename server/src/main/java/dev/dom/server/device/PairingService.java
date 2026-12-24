package dev.dom.server.device;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import dev.dom.server.audit.AuditService;
import dev.dom.server.auth.Tokens;
import dev.dom.server.common.ApiException;
import dev.dom.server.config.DomProperties;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PairingService {

	private final JdbcTemplate jdbc;
	private final Gson gson;
	private final AuditService audit;
	private final DomProperties properties;

	public PairingService(JdbcTemplate jdbc, Gson gson, AuditService audit, DomProperties properties) {
		this.jdbc = jdbc;
		this.gson = gson;
		this.audit = audit;
		this.properties = properties;
	}

	public PairingCode createPairingCode(UUID createdBy, String label) {
		String code = Tokens.pairingCode();
		Instant now = Instant.now();
		Instant expiresAt = now.plus(properties.getPairingCodeTtlSeconds(), ChronoUnit.SECONDS);
		String safeLabel = label == null ? null : label.trim();
		if (safeLabel != null && safeLabel.length() > 128) {
			throw ApiException.badRequest("invalid_label", "配对码标签过长");
		}
		jdbc.update("""
			INSERT INTO pairing_tokens(id, token_hash, label, expires_at, created_by, created_at)
			VALUES (?, ?, ?, ?, ?, ?)
			""", UUID.randomUUID().toString(), Tokens.sha256Hex(code), safeLabel,
			Timestamp.from(expiresAt), createdBy == null ? null : createdBy.toString(), Timestamp.from(now));
		audit.log("user", createdBy == null ? null : createdBy.toString(), "pairing_code.created",
			"pairing_code", null, safeLabel == null ? Map.of() : Map.of("label", safeLabel), null);
		return new PairingCode(code, expiresAt, safeLabel);
	}

	@Transactional
	public EnrollResult enroll(EnrollRequest request, String remoteIp) {
		if (request == null || request.pairingCode() == null || request.pairingCode().isBlank()) {
			throw ApiException.badRequest("pairing_code_required", "缺少配对码");
		}
		String codeHash = Tokens.sha256Hex(request.pairingCode().trim());
		List<String> labels = jdbc.query(
			"SELECT label FROM pairing_tokens WHERE token_hash = ? AND used_at IS NULL AND expires_at > ?",
			(rs, rowNum) -> rs.getString("label"), codeHash, Timestamp.from(Instant.now()));
		if (labels.isEmpty()) {
			throw ApiException.badRequest("invalid_pairing_code", "配对码无效、已使用或已过期");
		}
		int consumed = jdbc.update("""
			UPDATE pairing_tokens SET used_at = ?
			WHERE token_hash = ? AND used_at IS NULL AND expires_at > ?
			""", Timestamp.from(Instant.now()), codeHash, Timestamp.from(Instant.now()));
		if (consumed != 1) {
			throw ApiException.badRequest("invalid_pairing_code", "配对码无效、已使用或已过期");
		}
		String name = firstNonBlank(request.name(), labels.getFirst(), request.hostname());
		if (name == null || name.length() > 128) {
			throw ApiException.badRequest("invalid_device_name", "设备名称无效");
		}
		String sshHost = request.sshHost() == null || request.sshHost().isBlank()
			? remoteIp : request.sshHost().trim();
		int sshPort = request.sshPort() == null ? 22 : request.sshPort();
		if (sshPort < 1 || sshPort > 65535) {
			throw ApiException.badRequest("invalid_ssh_port", "SSH 端口无效");
		}
		String sshUser = request.sshUser() == null ? null : request.sshUser().trim();
		if (sshUser != null && sshUser.isEmpty()) {
			sshUser = null;
		}
		if (sshUser != null && sshUser.length() > 64) {
			throw ApiException.badRequest("invalid_ssh_user", "SSH 用户名过长");
		}
		String deviceId = UUID.randomUUID().toString();
		String rawDeviceToken = Tokens.random("dom_d_");
		Instant now = Instant.now();
		try {
			jdbc.update("""
				INSERT INTO devices(id, name, platform, os_info, hostname, ssh_host, ssh_port, ssh_user,
					status, agent_version, device_token_hash, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'offline', ?, ?, ?, ?)
				""", deviceId, name, firstNonBlank(request.platform(), "linux"), request.osInfo() == null ? null
					: gson.toJson(request.osInfo()), request.hostname(), sshHost, sshPort, sshUser,
				request.agentVersion(), Tokens.sha256Hex(rawDeviceToken), Timestamp.from(now),
				Timestamp.from(now));
		}
		catch (DuplicateKeyException ex) {
			throw ApiException.conflict("device_token_collision", "设备令牌冲突，请重试");
		}
		audit.log("agent", deviceId, "device.enrolled", "device", deviceId,
			Map.of("name", name, "sshHost", sshHost, "sshPort", sshPort,
				"sshUser", sshUser == null ? "" : sshUser), remoteIp);
		return new EnrollResult(UUID.fromString(deviceId), rawDeviceToken, properties.getProtocolVersion());
	}

	private String firstNonBlank(String... values) {
		for (String value : values) {
			if (value != null && !value.isBlank()) {
				return value.trim();
			}
		}
		return null;
	}

	public record PairingCode(String code, Instant expiresAt, String label) {
	}

	public record EnrollRequest(String pairingCode, String name, String platform, String hostname,
			String sshHost, Integer sshPort, String sshUser, String agentVersion, Map<String, Object> osInfo) {
	}

	public record EnrollResult(UUID deviceId, String deviceToken, int protocolVersion) {
	}
}
