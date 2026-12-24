package dev.dom.server.signing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import dev.dom.server.config.DomProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SigningServiceTests {

	@TempDir
	Path temporaryDirectory;

	@Test
	void generatesPersistentKeyPairWithRestrictedPermissions() throws Exception {
		DomProperties properties = new DomProperties();
		properties.setSigningKeyDir(temporaryDirectory.resolve("signing").toString());

		SigningService first = new SigningService(properties);
		assertTrue(first.keyId().startsWith("ed25519:"));
		assertEquals(32, java.util.Base64.getDecoder().decode(first.publicKeyBase64()).length);

		byte[] payload = "dom-capability-package-v1\nkey=test\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		String signature = first.sign(payload);
		assertTrue(first.verify(payload, signature));
		assertFalse(first.verify(payload, signature.substring(0, signature.length() - 4) + "AAAA"));
		assertFalse(new SigningService(properties).verify("tampered".getBytes(
			java.nio.charset.StandardCharsets.UTF_8), signature));

		SigningService second = new SigningService(properties);
		assertEquals(first.keyId(), second.keyId());
		assertEquals(first.publicKeyBase64(), second.publicKeyBase64());
		assertTrue(second.verify(payload, signature));

		Path keyDirectory = temporaryDirectory.resolve("signing");
		assertEquals("rwx------", PosixFilePermissions.toString(
			Files.getPosixFilePermissions(keyDirectory)));
		assertEquals("rw-------", PosixFilePermissions.toString(
			Files.getPosixFilePermissions(keyDirectory.resolve("ed25519-private.pem"))));
		assertTrue(Files.exists(keyDirectory.resolve("ed25519-public.pem")));
	}
}
