package dev.dom.server.signing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.TreeMap;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Canonical JSON and content hashing shared by package and permit signing.
 * Objects are emitted with recursively sorted keys, without whitespace.
 * Arrays keep their original order. The same bytes are hashed on the device.
 */
public final class CanonicalJson {

	private CanonicalJson() {
	}

	public static String canonicalize(Gson gson, Object value) {
		JsonElement element = gson.toJsonTree(value == null ? java.util.Map.of() : value);
		return gson.toJson(sort(element));
	}

	private static JsonElement sort(JsonElement element) {
		if (element.isJsonObject()) {
			JsonObject sorted = new JsonObject();
			TreeMap<String, JsonElement> keys = new TreeMap<>();
			element.getAsJsonObject().entrySet()
				.forEach(entry -> keys.put(entry.getKey(), entry.getValue()));
			keys.forEach((key, value) -> sorted.add(key, sort(value)));
			return sorted;
		}
		if (element.isJsonArray()) {
			JsonArray array = new JsonArray();
			element.getAsJsonArray().forEach(item -> array.add(sort(item)));
			return array;
		}
		return element;
	}

	public static String sha512Hex(String text) {
		return sha512Hex(text.getBytes(StandardCharsets.UTF_8));
	}

	public static String sha512Hex(byte[] bytes) {
		return digestHex("SHA-512", bytes);
	}

	public static String sha256Hex(String text) {
		return digestHex("SHA-256", text.getBytes(StandardCharsets.UTF_8));
	}

	private static String digestHex(String algorithm, byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(bytes));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}
}
