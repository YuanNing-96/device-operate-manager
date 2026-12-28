package dev.dom.server.auth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class TotpAlgorithmTests {

	@Test
	void verifiesCurrentCodeAndRejectsWrongCode() {
		String secret = TotpAlgorithm.generateSecret();
		long step = 1_800_000_000L;
		Instant at = Instant.ofEpochSecond(step * 30);
		String code = TotpAlgorithm.code(secret, step);

		assertTrue(TotpAlgorithm.verify(secret, code, at));
		assertTrue(TotpAlgorithm.verify(secret, code, at.plusSeconds(30)));
		assertFalse(TotpAlgorithm.verify(secret, "000000", at));
		assertFalse(TotpAlgorithm.verify(secret, "not-a-code", at));
	}

	@Test
	void buildsStandardOtpAuthUri() {
		String uri = TotpAlgorithm.otpauthUri("admin", "JBSWY3DPEHPK3PXP");
		assertTrue(uri.startsWith("otpauth://totp/"));
		assertTrue(uri.contains("secret=JBSWY3DPEHPK3PXP"));
		assertTrue(uri.contains("issuer=DOM"));
	}
}
