package dev.dom.server.auth;

import java.sql.Timestamp;
import java.lang.reflect.Type;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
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
	private static final Type DEVICE_INFO_TYPE = new TypeToken<Map<String, Object>>() {
	}.getType();

	private final JdbcTemplate jdbc;
	private final PasswordEncoder passwordEncoder;
	private final DomProperties properties;
	private final Gson gson;
	private final AuditService audit;
	private final SetupTokenStore setupTokenStore;
	private final TotpService totpService;
	private final ReentrantLock setupLock = new ReentrantLock();

	public AuthService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder, DomProperties properties,
			Gson gson, AuditService audit, SetupTokenStore setupTokenStore, TotpService totpService) {
		this.jdbc = jdbc;
		this.passwordEncoder = passwordEncoder;
		this.properties = properties;
		this.gson = gson;
		this.audit = audit;
		this.setupTokenStore = setupTokenStore;
		this.totpService = totpService;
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

	public boolean isHumanSessionActive(UUID sessionId) {
		if (sessionId == null) {
			return false;
		}
		Long count = jdbc.queryForObject("""
			SELECT COUNT(*) FROM client_sessions s
			JOIN users u ON u.id = s.user_id
			WHERE s.id = ? AND s.revoked_at IS NULL AND s.expires_at > ? AND u.status = 'active'
			""", Long.class, sessionId.toString(), Timestamp.from(Instant.now()));
		return count != null && count > 0;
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
		return login(username, password, null, clientType, ip, userAgent);
	}

	public AuthResult login(String username, String password, String totpCode, String clientType,
			String ip, String userAgent) {
		String normalizedType = normalizeClientType(clientType);
		List<UserRow> users = jdbc.query("""
			SELECT id, username, password_hash, status, totp_enabled, totp_secret
			FROM users WHERE username = ?
			""", (rs, rowNum) -> new UserRow(
				UUID.fromString(rs.getString("id")),
				rs.getString("username"),
				rs.getString("password_hash"),
				rs.getString("status"),
				rs.getBoolean("totp_enabled"),
				rs.getString("totp_secret")), username);
		if (users.isEmpty()) {
			recordLogin(null, username, normalizedType, ip, userAgent, "failed", "unknown user");
			throw ApiException.unauthorized("invalid_credentials", "用户名或密码错误");
		}
		UserRow user = users.getFirst();
		if (!"active".equals(user.status()) || !passwordEncoder.matches(password, user.passwordHash())) {
			recordLogin(user.id(), username, normalizedType, ip, userAgent, "failed", "bad password or inactive user");
			throw ApiException.unauthorized("invalid_credentials", "用户名或密码错误");
		}
		if (user.totpEnabled()) {
			if (totpCode == null || totpCode.isBlank()) {
				recordLogin(user.id(), username, normalizedType, ip, userAgent, "failed", "totp_required");
				audit.log("user", user.id().toString(), "auth.login_denied", "user", user.id().toString(),
					Map.of("clientType", normalizedType, "reason", "totp_required"), ip);
				throw ApiException.unauthorized("totp_required", "请输入两步验证码");
			}
			String secret = user.totpSecret() == null ? null : totpService.decrypt(user.totpSecret());
			if (secret == null || !totpService.verify(secret, totpCode)) {
				recordLogin(user.id(), username, normalizedType, ip, userAgent, "failed", "invalid_totp");
				audit.log("user", user.id().toString(), "auth.login_denied", "user", user.id().toString(),
					Map.of("clientType", normalizedType, "reason", "invalid_totp"), ip);
				throw ApiException.unauthorized("invalid_totp", "两步验证码错误");
			}
		}
		Instant now = Instant.now();
		enforceSessionLimit(user, normalizedType, now, ip, userAgent);
		jdbc.update("UPDATE users SET last_login_at = ? WHERE id = ?", Timestamp.from(now), user.id());
		String token = createHumanSession(user.id(), normalizedType, ip, userAgent);
		recordLogin(user.id(), username, normalizedType, ip, userAgent, "success", null);
		audit.log("user", user.id().toString(), "auth.login", "user", user.id().toString(),
			Map.of("clientType", normalizedType, "ip", ip == null ? "" : ip), ip);
		return new AuthResult(token, user.id(), user.username());
	}

	public boolean isTotpEnabled(UUID userId) {
		List<Boolean> rows = jdbc.query("SELECT totp_enabled FROM users WHERE id = ?",
			(rs, rowNum) -> rs.getBoolean("totp_enabled"), userId.toString());
		return !rows.isEmpty() && Boolean.TRUE.equals(rows.getFirst());
	}

	public TotpSetup startTotpSetup(UUID userId, String username, String ip) {
		UserTotpRow user = loadTotpState(userId);
		if (user.enabled()) {
			throw ApiException.conflict("totp_already_enabled", "两步验证已经开启");
		}
		String secret = totpService.generateSecret();
		jdbc.update("UPDATE users SET totp_secret = ?, totp_enabled = 0 WHERE id = ?",
			totpService.encrypt(secret), userId.toString());
		audit.log("user", userId.toString(), "auth.totp_setup", "user", userId.toString(), Map.of(), ip);
		return new TotpSetup(secret, totpService.otpauthUri(username, secret));
	}

	public void confirmTotp(UUID userId, String code, String ip) {
		UserTotpRow user = loadTotpState(userId);
		if (user.enabled()) {
			throw ApiException.conflict("totp_already_enabled", "两步验证已经开启");
		}
		if (user.secret() == null || user.secret().isBlank()) {
			throw ApiException.badRequest("totp_setup_required", "请先开始设置两步验证");
		}
		if (!totpService.verify(totpService.decrypt(user.secret()), code)) {
			throw ApiException.badRequest("invalid_totp_code", "两步验证码错误");
		}
		jdbc.update("UPDATE users SET totp_enabled = 1 WHERE id = ?", userId.toString());
		audit.log("user", userId.toString(), "auth.totp_enabled", "user", userId.toString(), Map.of(), ip);
	}

	public void disableTotp(UUID userId, String code, String ip) {
		UserTotpRow user = loadTotpState(userId);
		if (!user.enabled()) {
			throw ApiException.conflict("totp_not_enabled", "两步验证未开启");
		}
		if (user.secret() == null || user.secret().isBlank()
				|| !totpService.verify(totpService.decrypt(user.secret()), code)) {
			throw ApiException.badRequest("invalid_totp_code", "两步验证码错误");
		}
		jdbc.update("UPDATE users SET totp_secret = NULL, totp_enabled = 0 WHERE id = ?", userId.toString());
		audit.log("user", userId.toString(), "auth.totp_disabled", "user", userId.toString(), Map.of(), ip);
	}

	public void changePassword(UUID userId, String currentPassword, String newPassword, String ip) {
		List<String> hashes = jdbc.query("SELECT password_hash FROM users WHERE id = ?",
			(rs, rowNum) -> rs.getString("password_hash"), userId.toString());
		if (hashes.isEmpty()) {
			throw ApiException.notFound("user_not_found", "用户不存在");
		}
		String currentHash = hashes.getFirst();
		if (currentPassword == null || !passwordEncoder.matches(currentPassword, currentHash)) {
			throw ApiException.unauthorized("invalid_current_password", "当前密码错误");
		}
		validateNewPassword(newPassword);
		if (passwordEncoder.matches(newPassword, currentHash)) {
			throw ApiException.badRequest("password_unchanged", "新密码不能与当前密码相同");
		}
		jdbc.update("UPDATE users SET password_hash = ? WHERE id = ?",
			passwordEncoder.encode(newPassword), userId.toString());
		audit.log("user", userId.toString(), "auth.password_change", "user", userId.toString(), Map.of(), ip);
	}

	private void enforceSessionLimit(UserRow user, String clientType, Instant now, String ip, String userAgent) {
		int limit = properties.sessionLimitFor(clientType);
		if (limit <= 0) {
			return;
		}
		Long active = jdbc.queryForObject("""
			SELECT COUNT(*) FROM client_sessions
			WHERE user_id = ? AND client_type = ? AND revoked_at IS NULL AND expires_at > ?
			""", Long.class, user.id().toString(), clientType, Timestamp.from(now));
		if (active != null && active >= limit) {
			recordLogin(user.id(), user.username(), clientType, ip, userAgent, "failed",
				"session limit reached");
			audit.log("user", user.id().toString(), "auth.login_denied", "user", user.id().toString(),
				Map.of("clientType", clientType, "reason", "session_limit"), ip);
			throw ApiException.conflict("session_limit_reached",
				"该客户端类型的登录数已达上限，请先在已登录设备退出");
		}
	}

	public List<SessionView> listSessions(UUID userId, UUID currentSessionId) {
		Instant now = Instant.now();
		return jdbc.query("""
			SELECT id, client_type, device_info, ip, login_at, last_seen_at, expires_at
			FROM client_sessions
			WHERE user_id = ? AND revoked_at IS NULL AND expires_at > ?
			ORDER BY login_at DESC
			""", (rs, rowNum) -> {
				UUID id = UUID.fromString(rs.getString("id"));
				Timestamp lastSeen = rs.getTimestamp("last_seen_at");
				return new SessionView(
					id,
					rs.getString("client_type"),
					parseDeviceInfo(rs.getString("device_info")),
					rs.getString("ip"),
					rs.getTimestamp("login_at").toInstant(),
					lastSeen == null ? null : lastSeen.toInstant(),
					rs.getTimestamp("expires_at").toInstant(),
					id.equals(currentSessionId));
			}, userId.toString(), Timestamp.from(now));
	}

	public void revokeSession(UUID userId, UUID sessionId, UUID currentSessionId, String ip) {
		Integer count = jdbc.queryForObject("""
			SELECT COUNT(*) FROM client_sessions WHERE id = ? AND user_id = ?
			""", Integer.class, sessionId.toString(), userId.toString());
		if (count == null || count == 0) {
			throw ApiException.notFound("session_not_found", "会话不存在");
		}
		int updated = jdbc.update("""
			UPDATE client_sessions SET revoked_at = ?
			WHERE id = ? AND user_id = ? AND revoked_at IS NULL
			""", Timestamp.from(Instant.now()), sessionId.toString(), userId.toString());
		if (updated > 0) {
			audit.log("user", userId.toString(), "auth.session_revoke", "session",
				sessionId.toString(), Map.of("current", sessionId.equals(currentSessionId)), ip);
		}
	}

	public List<LoginHistoryView> loginHistory(UUID userId, String username, int limit) {
		int safeLimit = Math.max(1, Math.min(limit, 200));
		return jdbc.query("""
			SELECT id, username, client_type, device_info, ip, result, reason, occurred_at
			FROM login_history
			WHERE user_id = ? OR (user_id IS NULL AND username = ?)
			ORDER BY occurred_at DESC
			LIMIT ?
			""", (rs, rowNum) -> new LoginHistoryView(
				rs.getLong("id"),
				rs.getString("username"),
				rs.getString("client_type"),
				parseDeviceInfo(rs.getString("device_info")),
				rs.getString("ip"),
				rs.getString("result"),
				rs.getString("reason"),
				rs.getTimestamp("occurred_at").toInstant()),
			userId.toString(), username, safeLimit);
	}

	private Map<String, Object> parseDeviceInfo(String json) {
		if (json == null || json.isBlank()) {
			return Map.of();
		}
		Map<String, Object> parsed = gson.fromJson(json, DEVICE_INFO_TYPE);
		return parsed == null ? Map.of() : parsed;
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
		validateNewPassword(password);
	}

	private void validateNewPassword(String password) {
		if (password == null || password.length() < 8) {
			throw ApiException.badRequest("weak_password", "密码至少 8 个字符");
		}
		if (password.length() > 128) {
			throw ApiException.badRequest("password_too_long", "密码过长");
		}
	}

	private UserTotpRow loadTotpState(UUID userId) {
		List<UserTotpRow> rows = jdbc.query("""
			SELECT totp_enabled, totp_secret FROM users WHERE id = ?
			""", (rs, rowNum) -> new UserTotpRow(
				rs.getBoolean("totp_enabled"),
				rs.getString("totp_secret")), userId.toString());
		if (rows.isEmpty()) {
			throw ApiException.notFound("user_not_found", "用户不存在");
		}
		return rows.getFirst();
	}

	public record AuthResult(String token, UUID userId, String username) {
	}

	public record TotpSetup(String secret, String otpauthUri) {
	}

	public record SessionView(UUID id, String clientType, Map<String, Object> deviceInfo, String ip,
			Instant loginAt, Instant lastSeenAt, Instant expiresAt, boolean current) {
	}

	public record LoginHistoryView(long id, String username, String clientType,
			Map<String, Object> deviceInfo, String ip, String result, String reason, Instant occurredAt) {
	}

	private record UserRow(UUID id, String username, String passwordHash, String status, boolean totpEnabled,
			String totpSecret) {
	}

	private record UserTotpRow(boolean enabled, String secret) {
	}

	private record HumanSessionRow(UUID sessionId, UUID userId, String username, Instant expiresAt,
			Instant revokedAt, String userStatus) {
	}

	private record DshTokenRow(UUID id, String name) {
	}
}
