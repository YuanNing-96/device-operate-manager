package dev.dom.server.signing;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

import dev.dom.server.config.DomProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Server-side Ed25519 signing key. The private key is kept in a 0600 file
 * inside a 0700 directory and is never returned by an API.
 */
@Service
public class SigningService {

	private static final Logger log = LoggerFactory.getLogger(SigningService.class);
	private static final String PRIVATE_KEY_FILE = "ed25519-private.pem";
	private static final String PUBLIC_KEY_FILE = "ed25519-public.pem";

	private final String algorithm = "Ed25519";
	private final String keyId;
	private final String publicKeyBase64;
	private final String publicKeyPem;
	private final PrivateKey privateKey;
	private final PublicKey publicKey;

	public SigningService(DomProperties properties) {
		Path keyDir = Path.of(properties.getSigningKeyDir());
		try {
			ensureDirectory(keyDir);
			try (FileChannel lockChannel = FileChannel.open(keyDir.resolve(".lock"),
					StandardOpenOption.CREATE, StandardOpenOption.WRITE);
				FileLock ignored = lockChannel.lock()) {
				Path privatePath = keyDir.resolve(PRIVATE_KEY_FILE);
				Path publicPath = keyDir.resolve(PUBLIC_KEY_FILE);
				if (!Files.exists(privatePath) && !Files.exists(publicPath)) {
					generate(privatePath, publicPath);
					log.info("Generated Ed25519 signing key pair in {}", keyDir);
				}
				else if (!Files.exists(privatePath) || !Files.exists(publicPath)) {
					throw new IllegalStateException("Incomplete signing key pair in " + keyDir);
				}
				this.privateKey = readPrivateKey(privatePath);
				this.publicKey = readPublicKey(publicPath);
			}
			byte[] encoded = publicKey.getEncoded();
			if (encoded.length < 32) {
				throw new IllegalStateException("Unexpected Ed25519 public key encoding");
			}
			byte[] raw = Arrays.copyOfRange(encoded, encoded.length - 32, encoded.length);
			this.publicKeyBase64 = Base64.getEncoder().encodeToString(raw);
			this.keyId = "ed25519:" + HexFormat.of().formatHex(
				java.security.MessageDigest.getInstance("SHA-256").digest(raw)).substring(0, 32);
			this.publicKeyPem = pem("PUBLIC KEY", encoded);
		}
		catch (IOException | java.security.GeneralSecurityException ex) {
			throw new IllegalStateException("Cannot load signing key", ex);
		}
	}

	public String algorithm() {
		return algorithm;
	}

	public String keyId() {
		return keyId;
	}

	public String publicKeyBase64() {
		return publicKeyBase64;
	}

	public String publicKeyPem() {
		return publicKeyPem;
	}

	public String sign(byte[] payload) {
		try {
			Signature signature = Signature.getInstance("Ed25519");
			signature.initSign(privateKey);
			signature.update(payload);
			return Base64.getEncoder().encodeToString(signature.sign());
		}
		catch (java.security.GeneralSecurityException ex) {
			throw new IllegalStateException("Cannot sign payload", ex);
		}
	}

	public boolean verify(byte[] payload, String signatureBase64) {
		if (signatureBase64 == null || signatureBase64.isBlank()) {
			return false;
		}
		try {
			Signature signature = Signature.getInstance("Ed25519");
			signature.initVerify(publicKey);
			signature.update(payload);
			return signature.verify(Base64.getDecoder().decode(signatureBase64));
		}
		catch (IllegalArgumentException | java.security.GeneralSecurityException ex) {
			return false;
		}
	}

	public PublicKeyView publicKeyView() {
		return new PublicKeyView(algorithm, keyId, publicKeyBase64, publicKeyPem);
	}

	public record PublicKeyView(String algorithm, String keyId, String publicKey, String publicKeyPem) {
	}

	private void generate(Path privatePath, Path publicPath) throws IOException, java.security.GeneralSecurityException {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
		KeyPair pair = generator.generateKeyPair();
		writeSecret(privatePath, pem("PRIVATE KEY", pair.getPrivate().getEncoded()));
		writeAtomically(publicPath, pem("PUBLIC KEY", pair.getPublic().getEncoded()));
	}

	private PrivateKey readPrivateKey(Path path) throws IOException, java.security.GeneralSecurityException {
		ensurePrivatePermissions(path);
		KeyFactory factory = KeyFactory.getInstance("Ed25519");
		return factory.generatePrivate(new PKCS8EncodedKeySpec(decodePem(path)));
	}

	private PublicKey readPublicKey(Path path) throws IOException, java.security.GeneralSecurityException {
		KeyFactory factory = KeyFactory.getInstance("Ed25519");
		return factory.generatePublic(new X509EncodedKeySpec(decodePem(path)));
	}

	private byte[] decodePem(Path path) throws IOException {
		String pem = Files.readString(path, StandardCharsets.US_ASCII);
		String[] lines = pem.split("\\R");
		StringBuilder base64 = new StringBuilder();
		for (String line : lines) {
			if (line.startsWith("-----") || line.isBlank()) {
				continue;
			}
			base64.append(line.trim());
		}
		return Base64.getDecoder().decode(base64.toString());
	}

	private String pem(String type, byte[] der) {
		String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
			.encodeToString(der);
		return "-----BEGIN " + type + "-----\n" + base64 + "\n-----END " + type + "-----\n";
	}

	private void ensureDirectory(Path directory) throws IOException {
		Files.createDirectories(directory);
		try {
			Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
		}
		catch (UnsupportedOperationException ignored) {
			// Non-POSIX filesystems rely on the deployment's filesystem permissions.
		}
	}

	private void ensurePrivatePermissions(Path path) throws IOException {
		try {
			var permissions = Files.getPosixFilePermissions(path);
			permissions.remove(java.nio.file.attribute.PosixFilePermission.GROUP_READ);
			permissions.remove(java.nio.file.attribute.PosixFilePermission.GROUP_WRITE);
			permissions.remove(java.nio.file.attribute.PosixFilePermission.OTHERS_READ);
			permissions.remove(java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE);
			Files.setPosixFilePermissions(path, permissions);
		}
		catch (UnsupportedOperationException ignored) {
			// Non-POSIX filesystems rely on the deployment's filesystem permissions.
		}
	}

	private void writeSecret(Path path, String content) throws IOException {
		Files.writeString(path, content, StandardCharsets.US_ASCII, StandardOpenOption.CREATE,
			StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
		try {
			Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
		}
		catch (UnsupportedOperationException ignored) {
			// Non-POSIX filesystems rely on the deployment's filesystem permissions.
		}
	}

	private void writeAtomically(Path path, String content) throws IOException {
		Path temporary = Files.createTempFile(path.getParent(), "public-", ".tmp");
		try {
			writeSecret(temporary, content);
			try {
				Files.setPosixFilePermissions(temporary, PosixFilePermissions.fromString("rw-r--r--"));
			}
			catch (UnsupportedOperationException ignored) {
				// Non-POSIX filesystems rely on the deployment's filesystem permissions.
			}
			Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE,
				StandardCopyOption.REPLACE_EXISTING);
		}
		finally {
			Files.deleteIfExists(temporary);
		}
	}
}
