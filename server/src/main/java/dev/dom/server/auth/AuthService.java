package dev.dom.server.auth;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

import com.google.gson.Gson;
import dev.dom.server.audit.AuditService;
import dev.dom.server.common.ApiException;
import dev.dom.server.config.DomProperties;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

	private static final Set<String> CLIENT_TYPES = Set.of("web", "phone", "desktop");

	private final JdbcTemplate jdbc;
	private final PasswordEncoder passwordEncoder;
	private final DomProperties properties;
	private final Gson gson;
	private final AuditService audit;
	private final SetupTokenStore setupTokenStore;
	private final ReentrantLock setupLock = new ReentrantLock();

	public AuthService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder, DomProperties properties,
			Gson gson, AuditService audit, SetupTokenStore setupTokenStore) {
		this.jdbc = jdbc;
		this.passwordEncoder = passwordEncoder;
		this.properties = properties;
		this.gson = gson;
		this.audit = audit;
		this.setupTokenStore = setupTokenStore;
	}

	public boolean setupRequired() {
		Long count = jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class);
		return count == null || count == 0;
	}

	public Optional<AuthPrincipal> authenticate(String rawToken) {
		if (rawToken == null || rawToken.isBlank()) {
			return Optional.empty();
		}
		String hash = Tokens.sha256Hex(rawToken);
		if (rawToken.startsWith("dom_h_")) {
			return authenticateHuman(hash);
		}
		if (rawToken.startsWith("dom_dsh_") || rawToken.startsWith("dom_m_")) {
			return authenticateDsh(hash);
		}
		return Optional.empty();
	}

	private Optional<AuthPrincipal> authenticateHuman(String hash) {
		List<HumanSessionRow> rows = jdbc.query("""
			SELECT s.id AS session_id, s.user_id, s.expires_at, s.revoked_at, u.username, u.status AS user_status
			FROM client_sessions s
			JOIN users u ON u.id = s.user_id
			WHERE s.token_hash = ?
			""", (rs, rowNum) -> new HumanSessionRow(
				UUID.fromString(rs.getString("session_id")),
				UUID.fromString(rs.getString("user_id")),
				rs.getString("username"),
				rs.getTimestamp("expires_at").toInstant(),
				rs.getTimestamp("revoked_at") == null ? null : rs.getTimestamp("revoked_at").toInstant(),
				rs.getString("user_status")), hash);
		if (rows.isEmpty()) {
			return Optional.empty();
		}
		HumanSessionRow row = rows.getFirst();
		Instant now = Instant.now();
		if (row.revokedAt() != null || !row.expiresAt().isAfter(now) || !"active".equals(row.userStatus())) {
			return Optional.empty();
		}
		return Optional.of(new AuthPrincipal(AuthPrincipal.Kind.HUMAN, row.userId(), row.sessionId(), row.username()));
	}

	private Optional<AuthPrincipal> authenticateDsh(String hash) {
		List<DshTokenRow> rows = jdbc.query("""
			SELECT id, name FROM dsh_tokens
			WHERE token_hash = ? AND status = 'active'
			""", (rs, rowNum) -> new DshTokenRow(
				UUID.fromString(rs.getString("id")),
				rs.getString("name")), hash);
		if (rows.isEmpty()) {
			return Optional.empty();
		}
		DshTokenRow row = rows.getFirst();
		jdbc.update("UPDATE dsh_tokens SET last_used_at = ? WHERE id = ?",
			Timestamp.from(Instant.now()), row.id().toString());
		return Optional.of(new AuthPrincipal(AuthPrincipal.Kind.DSH, row.id(), null, row.name()));
	}

	public AuthResult login(String username, String password, String clientType, String ip, String userAgent) {
		String normalizedType = normalizeClientType(clientType);
		List<UserRow> users = jdbc.query("""
			SELECT id, username, password_hash, status, totp_enabled
			FROM users WHERE username = ?
			""", (rs, rowNum) -> new UserRow(
				UUID.fromString(rs.getString("id")),
				rs.getString("username"),
				rs.getString("password_hash"),
				rs.getString("status"),
				rs.getBoolean("totp_enabled")), username);
		if (users.isEmpty()) {
			recordLogin(null, username, normalizedType, ip, userAgent, "failed", "unknown user");
			throw ApiException.unauthorized("invalid_credentials", "用户名或密码错误");
		}
		UserRow user = users.getFirst();
		if (!"active".equals(user.status()) || !passwordEncoder.matches(password, user.passwordHash())) {
			recordLogin(user.id(), username, normalizedType, ip, userAgent, "failed", "bad password or inactive user");
			throw ApiException.unauthorized("invalid_credentials", "用户名或密码错误");
		}
		Instant now = Instant.now();
		jdbc.update("UPDATE users SET last_login_at = ? WHERE id = ?", Timestamp.from(now), user.id());
		String token = createHumanSession(user.id(), normalizedType, ip, userAgent);
		recordLogin(user.id(), username, normalizedType, ip, userAgent, "success", null);
		audit.log("user", user.id().toString(), "auth.login", "user", user.id().toString(),
			Map.of("clientType", normalizedType, "ip", ip == null ? "" : ip), ip);
		return new AuthResult(token, user.id(), user.username());
	}

	public AuthResult setup(String setupToken, String username, String password, String ip, String userAgent) {
		setupLock.lock();
		try {
			if (!setupRequired()) {
				throw ApiException.conflict("setup_already_done", "管理员已经存在");
			}
			validateSetupInput(setupToken, username, password);
			if (!setupTokenStore.verify(setupToken)) {
				throw ApiException.forbidden("invalid_setup_token", "设置令牌无效");
			}
			UUID userId = UUID.randomUUID();
			Instant now = Instant.now();
			jdbc.update("""
				INSERT INTO users(id, username, password_hash, status, created_at)
				VALUES (?, ?, ?, 'active', ?)
				""", userId.toString(), username, passwordEncoder.encode(password), Timestamp.from(now));
			String token = createHumanSession(userId, "web", ip, userAgent);
			setupTokenStore.clear();
			audit.log("system", "setup", "auth.setup", "user", userId.toString(),
				Map.of("username", username), ip);
			return new AuthResult(token, userId, username);
		}
		finally {
			setupLock.unlock();
		}
	}

	public void logout(UUID sessionId, String ip, String username) {
		if (sessionId != null) {
			jdbc.update("UPDATE client_sessions SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL",
				Timestamp.from(Instant.now()), sessionId.toString());
		}
		audit.log("user", null, "auth.logout", "session", sessionId == null ? null : sessionId.toString(),
			Map.of("username", username == null ? "" : username), ip);
	}

	public String createHumanSession(UUID userId, String clientType, String ip, String userAgent) {
		UUID sessionId = UUID.randomUUID();
		String rawToken = Tokens.random("dom_h_");
		Instant now = Instant.now();
		Instant expiresAt = now.plus(properties.getHumanSessionTtlMinutes(), ChronoUnit.MINUTES);
		String deviceInfo = gson.toJson(Map.of("userAgent", userAgent == null ? "" : userAgent));
		jdbc.update("""
			INSERT INTO client_sessions(id, user_id, token_hash, client_type, device_info, ip,
				login_at, last_seen_at, expires_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", sessionId.toString(), userId.toString(), Tokens.sha256Hex(rawToken), clientType,
			deviceInfo, ip, Timestamp.from(now), Timestamp.from(now), Timestamp.from(expiresAt));
		return rawToken;
	}

	private void recordLogin(UUID userId, String username, String clientType, String ip,
			String userAgent, String result, String reason) {
		String deviceInfo = gson.toJson(Map.of("userAgent", userAgent == null ? "" : userAgent));
		jdbc.update("""
			INSERT INTO login_history(user_id, username, client_type, device_info, ip, result, reason, occurred_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?)
			""", userId == null ? null : userId.toString(), username, clientType, deviceInfo,
			ip, result, reason, Timestamp.from(Instant.now()));
	}

	private String normalizeClientType(String clientType) {
		if (clientType == null || clientType.isBlank()) {
			return "web";
		}
		String value = clientType.toLowerCase();
		if (!CLIENT_TYPES.contains(value)) {
			throw ApiException.badRequest("invalid_client_type", "不支持的客户端类型");
		}
		return value;
	}

	private void validateSetupInput(String setupToken, String username, String password) {
		if (setupToken == null || setupToken.isBlank()) {
			throw ApiException.badRequest("setup_token_required", "缺少设置令牌");
		}
		if (username == null || !username.matches("[A-Za-z0-9_.-]{3,64}")) {
			throw ApiException.badRequest("invalid_username", "用户名只能包含字母、数字、点、下划线和短横线，长度 3–64");
		}
		if (password == null || password.length() < 8) {
			throw ApiException.badRequest("weak_password", "密码至少 8 个字符");
		}
		if (password.length() > 128) {
			throw ApiException.badRequest("password_too_long", "密码过长");
		}
	}

	public record AuthResult(String token, UUID userId, String username) {
	}

	private record UserRow(UUID id, String username, String passwordHash, String status, boolean totpEnabled) {
	}

	private record HumanSessionRow(UUID sessionId, UUID userId, String username, Instant expiresAt,
			Instant revokedAt, String userStatus) {
	}

	private record DshTokenRow(UUID id, String name) {
	}
}
