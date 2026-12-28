package dev.dom.server.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.TestPropertySource;

import dev.dom.server.common.ApiException;
import dev.dom.server.config.DomProperties;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "dom.totp-key-file=target/test-totp.key")
@Transactional
class AuthServiceTests {

	@Autowired
	private AuthService authService;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private DomProperties properties;

	@Test
	void authenticatesDshTokensWithCurrentAndLegacyPrefixes() {
		for (String prefix : new String[] { "dom_dsh_", "dom_m_" }) {
			String raw = prefix + "auth-test-" + UUID.randomUUID();
			UUID tokenId = UUID.randomUUID();
			Instant now = Instant.now();
			jdbc.update("""
				INSERT INTO dsh_tokens(id, name, token_hash, token_prefix, status, created_at)
				VALUES (?, ?, ?, ?, 'active', ?)
				""", tokenId.toString(), "auth-test", Tokens.sha256Hex(raw),
				raw.substring(0, 12), Timestamp.from(now));

			AuthPrincipal principal = authService.authenticate(raw).orElseThrow();
			assertEquals(AuthPrincipal.Kind.DSH, principal.kind());
			assertEquals(tokenId, principal.id());
			assertTrue(jdbc.queryForObject("SELECT last_used_at IS NOT NULL FROM dsh_tokens WHERE id = ?",
				Boolean.class, tokenId.toString()));
		}
	}

	@Test
	void enforcesSessionLimitAndSupportsSessionAndHistoryQueries() {
		UUID userId = UUID.randomUUID();
		String username = "auth-limit-" + UUID.randomUUID();
		String password = "test-password-123";
		jdbc.update("""
			INSERT INTO users(id, username, password_hash, status, created_at)
			VALUES (?, ?, ?, 'active', ?)
			""", userId.toString(), username, passwordEncoder.encode(password), Timestamp.from(Instant.now()));

		int previousLimit = properties.getSessionLimitPhone();
		properties.setSessionLimitPhone(1);
		try {
			AuthService.AuthResult first = authService.login(username, password, "phone", "127.0.0.1", "test-agent");
			AuthPrincipal principal = authService.authenticate(first.token()).orElseThrow();
			assertNotNull(principal.sessionId());

			ApiException limitError = assertThrows(ApiException.class,
				() -> authService.login(username, password, "phone", "127.0.0.1", "test-agent"));
			assertEquals("session_limit_reached", limitError.getCode());

			var sessions = authService.listSessions(userId, principal.sessionId());
			assertEquals(1, sessions.size());
			assertTrue(sessions.getFirst().current());
			assertEquals("phone", sessions.getFirst().clientType());

			var history = authService.loginHistory(userId, username, 20);
			assertTrue(history.stream().anyMatch(entry -> "success".equals(entry.result())));
			assertTrue(history.stream().anyMatch(entry -> "failed".equals(entry.result())
				&& "session limit reached".equals(entry.reason())));

			authService.revokeSession(userId, sessions.getFirst().id(), principal.sessionId(), "127.0.0.1");
			assertTrue(authService.listSessions(userId, principal.sessionId()).isEmpty());
			assertNotNull(authService.login(username, password, "phone", "127.0.0.1", "test-agent").token());
		} finally {
			properties.setSessionLimitPhone(previousLimit);
		}
	}

	@Test
	void totpIsOptionalAndCanBeEnabledAndDisabled() {
		UUID userId = UUID.randomUUID();
		String username = "auth-totp-" + UUID.randomUUID();
		String password = "test-password-123";
		jdbc.update("""
			INSERT INTO users(id, username, password_hash, status, created_at)
			VALUES (?, ?, ?, 'active', ?)
			""", userId.toString(), username, passwordEncoder.encode(password), Timestamp.from(Instant.now()));

		AuthService.AuthResult initial = authService.login(username, password, "web", "127.0.0.1", "test-agent");
		AuthPrincipal initialPrincipal = authService.authenticate(initial.token()).orElseThrow();
		authService.revokeSession(userId, initialPrincipal.sessionId(), initialPrincipal.sessionId(), "127.0.0.1");

		AuthService.TotpSetup setup = authService.startTotpSetup(userId, username, "127.0.0.1");
		long step = Instant.now().getEpochSecond() / 30;
		authService.confirmTotp(userId, TotpAlgorithm.code(setup.secret(), step), "127.0.0.1");
		assertTrue(authService.isTotpEnabled(userId));

		ApiException required = assertThrows(ApiException.class,
			() -> authService.login(username, password, null, "phone", "127.0.0.1", "test-agent"));
		assertEquals("totp_required", required.getCode());
		ApiException wrong = assertThrows(ApiException.class,
			() -> authService.login(username, password, "000000", "phone", "127.0.0.1", "test-agent"));
		assertEquals("invalid_totp", wrong.getCode());

		String currentCode = TotpAlgorithm.code(setup.secret(), Instant.now().getEpochSecond() / 30);
		assertNotNull(authService.login(username, password, currentCode, "phone", "127.0.0.1", "test-agent").token());

		authService.disableTotp(userId, currentCode, "127.0.0.1");
		assertTrue(!authService.isTotpEnabled(userId));
		assertNotNull(authService.login(username, password, "desktop", "127.0.0.1", "test-agent").token());
	}

	@Test
	void changesPasswordAfterVerifyingCurrentPassword() {
		UUID userId = UUID.randomUUID();
		String username = "auth-password-" + UUID.randomUUID();
		String oldPassword = "test-password-123";
		String newPassword = "new-password-456";
		jdbc.update("""
			INSERT INTO users(id, username, password_hash, status, created_at)
			VALUES (?, ?, ?, 'active', ?)
			""", userId.toString(), username, passwordEncoder.encode(oldPassword), Timestamp.from(Instant.now()));

		ApiException wrong = assertThrows(ApiException.class,
			() -> authService.changePassword(userId, "wrong-password", newPassword, "127.0.0.1"));
		assertEquals("invalid_current_password", wrong.getCode());

		authService.changePassword(userId, oldPassword, newPassword, "127.0.0.1");
		ApiException oldLogin = assertThrows(ApiException.class,
			() -> authService.login(username, oldPassword, "web", "127.0.0.1", "test-agent"));
		assertEquals("invalid_credentials", oldLogin.getCode());
		assertNotNull(authService.login(username, newPassword, "web", "127.0.0.1", "test-agent").token());
	}
}
