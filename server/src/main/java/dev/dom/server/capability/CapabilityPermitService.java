package dev.dom.server.capability;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import dev.dom.server.config.DomProperties;
import dev.dom.server.signing.CanonicalJson;
import dev.dom.server.signing.SigningPayloads;
import dev.dom.server.signing.SigningService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Issues short-lived, signed permits for already approved/queued operations.
 * A permit is scoped to one operation, device, capability version and the
 * canonical params hash; the device verifies it with the pinned public key.
 */
@Service
public class CapabilityPermitService {

	private final JdbcTemplate jdbc;
	private final Gson gson;
	private final SigningService signingService;
	private final DomProperties properties;

	public CapabilityPermitService(JdbcTemplate jdbc, Gson gson, SigningService signingService,
			DomProperties properties) {
		this.jdbc = jdbc;
		this.gson = gson;
		this.signingService = signingService;
		this.properties = properties;
	}

	public record SignedPermit(
		UUID id,
		UUID operationId,
		UUID deviceId,
		String capabilityKey,
		String capabilityVersion,
		String paramsSha512,
		Instant expiresAt,
		String payload,
		String signature,
		String signingKeyId) {
	}

	public SignedPermit issue(UUID operationId, UUID deviceId, String capabilityKey,
			String capabilityVersion, Map<String, Object> params) {
		Instant now = Instant.now();
		long ttlSeconds = Math.max(1, properties.getPermitTtlSeconds());
		Instant expiresAt = now.plusSeconds(ttlSeconds);
		UUID id = UUID.randomUUID();
		String canonicalParams = CanonicalJson.canonicalize(gson, params == null ? Map.of() : params);
		String paramsSha512 = CanonicalJson.sha512Hex(canonicalParams);
		String payload = SigningPayloads.permitPayload(signingService.keyId(), id.toString(),
			operationId.toString(), deviceId.toString(), capabilityKey, capabilityVersion,
			paramsSha512, expiresAt);
		String signature = signingService.sign(payload.getBytes(StandardCharsets.UTF_8));
		jdbc.update("""
			INSERT INTO capability_operation_permits(id, operation_id, device_id, capability_key,
				capability_version, params_sha512, payload, signature, expires_at, created_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", id.toString(), operationId.toString(), deviceId.toString(), capabilityKey,
			capabilityVersion, paramsSha512, payload, signature, Timestamp.from(expiresAt),
			Timestamp.from(now));
		return new SignedPermit(id, operationId, deviceId, capabilityKey, capabilityVersion,
			paramsSha512, expiresAt, payload, signature, signingService.keyId());
	}

	public SignedPermit latest(UUID operationId) {
		List<SignedPermit> rows = jdbc.query("""
			SELECT id, operation_id, device_id, capability_key, capability_version, params_sha512,
				expires_at, payload, signature
			FROM capability_operation_permits WHERE operation_id = ? ORDER BY created_at DESC LIMIT 1
			""", (rs, rowNum) -> new SignedPermit(
				UUID.fromString(rs.getString("id")),
				UUID.fromString(rs.getString("operation_id")),
				UUID.fromString(rs.getString("device_id")),
				rs.getString("capability_key"),
				rs.getString("capability_version"),
				rs.getString("params_sha512"),
				rs.getTimestamp("expires_at").toInstant(),
				rs.getString("payload"),
				rs.getString("signature"),
				rs.getString("payload").lines().filter(line -> line.startsWith("keyId="))
					.map(line -> line.substring("keyId=".length())).findFirst().orElse(null)),
			operationId.toString());
		return rows.isEmpty() ? null : rows.getFirst();
	}
}
