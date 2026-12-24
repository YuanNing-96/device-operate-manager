package dev.dom.server.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class AuthServiceTests {

	@Autowired
	private AuthService authService;

	@Autowired
	private JdbcTemplate jdbc;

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
}
