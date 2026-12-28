package dev.dom.server.auth;

import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class TotpAlgorithm {

	private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
	private static final SecureRandom RANDOM = new SecureRandom();
	private static final int DIGITS = 6;
	private static final long PERIOD_SECONDS = 30;

	private TotpAlgorithm() {
	}

	static String generateSecret() {
		byte[] bytes = new byte[20];
		RANDOM.nextBytes(bytes);
		return base32Encode(bytes);
	}

	static boolean verify(String secret, String code) {
		return verify(secret, code, Instant.now());
	}

	static boolean verify(String secret, String code, Instant now) {
		if (secret == null || secret.isBlank() || code == null) {
			return false;
		}
		String normalized = code.replaceAll("\\s+", "");
		if (!normalized.matches("\\d{6}")) {
			return false;
		}
		long step = now.getEpochSecond() / PERIOD_SECONDS;
		byte[] expected = normalized.getBytes(StandardCharsets.US_ASCII);
		for (long candidate = step - 1; candidate <= step + 1; candidate++) {
			byte[] actual = code(secret, candidate).getBytes(StandardCharsets.US_ASCII);
			if (MessageDigest.isEqual(expected, actual)) {
				return true;
			}
		}
		return false;
	}

	static String code(String secret, long counter) {
		try {
			byte[] key = base32Decode(secret);
			byte[] data = ByteBuffer.allocate(8).putLong(counter).array();
			Mac mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(key, "HmacSHA1"));
			byte[] hash = mac.doFinal(data);
			int offset = hash[hash.length - 1] & 0x0f;
			int binary = ((hash[offset] & 0x7f) << 24)
				| ((hash[offset + 1] & 0xff) << 16)
				| ((hash[offset + 2] & 0xff) << 8)
				| (hash[offset + 3] & 0xff);
			int otp = binary % 1_000_000;
			return String.format(Locale.ROOT, "%0" + DIGITS + "d", otp);
		} catch (Exception ex) {
			throw new IllegalStateException("could not calculate TOTP code", ex);
		}
	}

	static String otpauthUri(String username, String secret) {
		String label = URLEncoder.encode("DOM:" + username, StandardCharsets.UTF_8).replace("+", "%20");
		String issuer = URLEncoder.encode("DOM", StandardCharsets.UTF_8);
		return "otpauth://totp/" + label + "?secret=" + secret + "&issuer=" + issuer
			+ "&algorithm=SHA1&digits=" + DIGITS + "&period=" + PERIOD_SECONDS;
	}

	private static String base32Encode(byte[] data) {
		StringBuilder result = new StringBuilder();
		int buffer = 0;
		int bits = 0;
		for (byte value : data) {
			buffer = (buffer << 8) | (value & 0xff);
			bits += 8;
			while (bits >= 5) {
				result.append(BASE32_ALPHABET.charAt((buffer >> (bits - 5)) & 31));
				bits -= 5;
			}
		}
		if (bits > 0) {
			result.append(BASE32_ALPHABET.charAt((buffer << (5 - bits)) & 31));
		}
		return result.toString();
	}

	private static byte[] base32Decode(String secret) {
		String value = secret.replaceAll("\\s+", "").replace("=", "").toUpperCase(Locale.ROOT);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		int buffer = 0;
		int bits = 0;
		for (char character : value.toCharArray()) {
			int index = BASE32_ALPHABET.indexOf(character);
			if (index < 0) {
				throw new IllegalArgumentException("invalid Base32 TOTP secret");
			}
			buffer = (buffer << 5) | index;
			bits += 5;
			if (bits >= 8) {
				output.write((buffer >> (bits - 8)) & 0xff);
				bits -= 8;
			}
		}
		return output.toByteArray();
	}
}
