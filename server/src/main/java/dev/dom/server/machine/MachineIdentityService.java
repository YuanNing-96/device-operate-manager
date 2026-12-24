package dev.dom.server.machine;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import dev.dom.server.audit.AuditService;
import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.auth.Tokens;
import dev.dom.server.capability.CapabilityResourceService;
import dev.dom.server.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class MachineIdentityService {

	private static final List<String> DEFAULT_SCOPES = List.of(
		"operation:create", "operation:read", "resource:revoke", "device:read");

	private final JdbcTemplate jdbc;
	private final Gson gson;
	private final AuditService audit;
	private final CapabilityResourceService resourceService;

	public MachineIdentityService(JdbcTemplate jdbc, Gson gson, AuditService audit,
			CapabilityResourceService resourceService) {
		this.jdbc = jdbc;
		this.gson = gson;
		this.audit = audit;
		this.resourceService = resourceService;
	}

	public CreatedIdentity create(UUID createdBy, String name) {
		String safeName = name == null ? "" : name.trim();
		if (safeName.isEmpty() || safeName.length() > 128) {
			throw ApiException.badRequest("invalid_name", "机器身份名称长度必须为 1–128");
		}
		String token = Tokens.random("dom_m_");
		UUID id = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO machine_identities(id, name, token_hash, token_prefix, scopes, status,
				created_by, created_at)
			VALUES (?, ?, ?, ?, ?, 'active', ?, ?)
			""", id.toString(), safeName, Tokens.sha256Hex(token), token.substring(0, Math.min(12, token.length())),
			gson.toJson(DEFAULT_SCOPES), createdBy == null ? null : createdBy.toString(), Timestamp.from(now));
		audit.log("user", createdBy == null ? null : createdBy.toString(), "machine_identity.created",
			"machine_identity", id.toString(), Map.of("name", safeName), null);
		return new CreatedIdentity(token, view(id));
	}

	public List<MachineIdentityView> list() {
		return jdbc.query("""
			SELECT id, name, token_prefix, scopes, status, created_at, last_used_at, revoked_at
			FROM machine_identities ORDER BY created_at DESC
			""", (rs, rowNum) -> mapView(rs));
	}

	public void revoke(UUID id, UUID actorId, String ip) {
		int updated = jdbc.update("""
			UPDATE machine_identities SET status = 'revoked', revoked_at = ?
			WHERE id = ? AND status = 'active'
			""", Timestamp.from(Instant.now()), id.toString());
		if (updated == 1) {
			audit.log("user", actorId == null ? null : actorId.toString(), "machine_identity.revoked",
				"machine_identity", id.toString(), Map.of(), null);
			AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, actorId, null, null);
			for (CapabilityResourceService.ResourceView resource : resourceService.listForMachine(id)) {
				if (!List.of("active", "cleanup_failed").contains(resource.status())) {
					continue;
				}
				try {
					resourceService.revoke(resource.id(), human, ip);
				}
				catch (Exception ignored) {
					// The resource will still expire; never fail identity revocation because of one resource.
				}
			}
		}
	}

	private MachineIdentityView view(UUID id) {
		List<MachineIdentityView> rows = jdbc.query("""
			SELECT id, name, token_prefix, scopes, status, created_at, last_used_at, revoked_at
			FROM machine_identities WHERE id = ?
			""", (rs, rowNum) -> mapView(rs), id.toString());
		if (rows.isEmpty()) {
			throw ApiException.notFound("machine_identity_not_found", "机器身份不存在");
		}
		return rows.getFirst();
	}

	private MachineIdentityView mapView(java.sql.ResultSet rs) throws java.sql.SQLException {
		Instant createdAt = rs.getTimestamp("created_at").toInstant();
		Instant lastUsedAt = rs.getTimestamp("last_used_at") == null
			? null : rs.getTimestamp("last_used_at").toInstant();
		Instant revokedAt = rs.getTimestamp("revoked_at") == null
			? null : rs.getTimestamp("revoked_at").toInstant();
		return new MachineIdentityView(
			UUID.fromString(rs.getString("id")),
			rs.getString("name"),
			rs.getString("token_prefix"),
			rs.getString("scopes"),
			rs.getString("status"),
			createdAt,
			lastUsedAt,
			revokedAt);
	}

	public record MachineIdentityView(UUID id, String name, String tokenPrefix, String scopes,
			String status, Instant createdAt, Instant lastUsedAt, Instant revokedAt) {
	}

	public record CreatedIdentity(String token, MachineIdentityView identity) {
	}
}
