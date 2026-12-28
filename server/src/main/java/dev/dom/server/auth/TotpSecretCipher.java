package dev.dom.server.auth;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import dev.dom.server.config.DomProperties;
import org.springframework.stereotype.Component;

@Component
public class TotpSecretCipher {

	private final DomProperties properties;
	private final SecureRandom random = new SecureRandom();
	private volatile SecretKey key;

	public TotpSecretCipher(DomProperties properties) {
		this.properties = properties;
	}

	public String encrypt(String plaintext) {
		try {
			byte[] iv = new byte[12];
			random.nextBytes(iv);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(128, iv));
			byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
			byte[] output = new byte[iv.length + encrypted.length];
			System.arraycopy(iv, 0, output, 0, iv.length);
			System.arraycopy(encrypted, 0, output, iv.length, encrypted.length);
			return Base64.getEncoder().encodeToString(output);
		} catch (Exception ex) {
			throw new IllegalStateException("could not encrypt TOTP secret", ex);
		}
	}

	public String decrypt(String stored) {
		try {
			byte[] input = Base64.getDecoder().decode(stored);
			if (input.length < 13) {
				throw new IllegalArgumentException("invalid encrypted TOTP secret");
			}
			byte[] iv = new byte[12];
			byte[] encrypted = new byte[input.length - iv.length];
			System.arraycopy(input, 0, iv, 0, iv.length);
			System.arraycopy(input, iv.length, encrypted, 0, encrypted.length);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
			return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
		} catch (Exception ex) {
			throw new IllegalStateException("could not decrypt TOTP secret", ex);
		}
	}

	private SecretKey key() {
		SecretKey current = key;
		if (current != null) {
			return current;
		}
		synchronized (this) {
			if (key == null) {
				key = loadOrCreateKey();
			}
			return key;
		}
	}

	private SecretKey loadOrCreateKey() {
		try {
			Path path = Path.of(properties.getTotpKeyFile()).toAbsolutePath();
			Path parent = path.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			if (!Files.exists(path)) {
				byte[] raw = new byte[32];
				random.nextBytes(raw);
				Files.writeString(path, Base64.getEncoder().encodeToString(raw), StandardCharsets.UTF_8);
				try {
					Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
				} catch (UnsupportedOperationException ignored) {
					// Non-POSIX file systems are not the normal server target.
				}
			}
			byte[] raw = Base64.getDecoder().decode(Files.readString(path, StandardCharsets.UTF_8).trim());
			if (raw.length != 32) {
				throw new IllegalStateException("TOTP key file must contain 32 bytes (base64)");
			}
			return new SecretKeySpec(raw, "AES");
		} catch (IllegalStateException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new IllegalStateException("could not load or create TOTP key", ex);
		}
	}
}
