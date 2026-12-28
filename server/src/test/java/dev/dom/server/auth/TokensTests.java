package dev.dom.server.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TokensTests {

	@Test
	void hashesStableValues() {
		assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
			Tokens.sha256Hex("abc"));
		assertTrue(Tokens.constantTimeEquals("same", "same"));
		assertTrue(!Tokens.constantTimeEquals("same", "different"));
	}

	@Test
	void randomTokensUsePrefixAndDiffer() {
		String first = Tokens.random("dom_dsh_");
		String second = Tokens.random("dom_dsh_");
		assertTrue(first.startsWith("dom_dsh_"));
		assertNotEquals(first, second);
		assertTrue(Tokens.pairingCode().matches("DOM-[0-9A-F]{4}-[0-9A-F]{4}"));
	}
}
