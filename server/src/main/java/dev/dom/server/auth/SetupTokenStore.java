package dev.dom.server.auth;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import dev.dom.server.audit.AuditService;
import dev.dom.server.config.DomProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * First-run setup token. When the users table is empty the server writes a
 * random one-time token to a file (mode 0600). It is only used to create the
 * first administrator and is removed after setup.
 */
@Component
public class SetupTokenStore implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(SetupTokenStore.class);

	private final JdbcTemplate jdbc;
	private final Path tokenFile;
	private volatile String token;

	public SetupTokenStore(JdbcTemplate jdbc, DomProperties properties) {
		this.jdbc = jdbc;
		this.tokenFile = Path.of(properties.getSetupTokenFile()).toAbsolutePath().normalize();
	}

	@Override
	public void run(ApplicationArguments args) {
		try {
			if (usersExist()) {
				clear();
			}
			else {
				ensureToken();
				log.warn("First-run setup required. Read the one-time setup token from {}", tokenFile);
			}
		}
		catch (Exception ex) {
			log.error("Could not initialize the setup token file {}", tokenFile, ex);
		}
	}

	public synchronized boolean verify(String candidate) {
		String expected = token;
		if (expected == null) {
			try {
				expected = ensureToken();
			}
			catch (IOException ex) {
				throw new IllegalStateException("Cannot read setup token", ex);
			}
		}
		return Tokens.constantTimeEquals(expected, candidate);
	}

	public synchronized void clear() {
		token = null;
		try {
			Files.deleteIfExists(tokenFile);
		}
		catch (IOException ex) {
			log.warn("Could not remove setup token file {}", tokenFile, ex);
		}
	}

	private boolean usersExist() {
		Long count = jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class);
		return count != null && count > 0;
	}

	private String ensureToken() throws IOException {
		if (token != null) {
			return token;
		}
		if (Files.exists(tokenFile)) {
			String existing = Files.readString(tokenFile).trim();
			if (!existing.isBlank()) {
				token = existing;
				return token;
			}
		}
		Path parent = tokenFile.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		String generated = Tokens.random("dom_setup_");
		Files.writeString(tokenFile, generated + System.lineSeparator());
		try {
			Files.setPosixFilePermissions(tokenFile, PosixFilePermissions.fromString("rw-------"));
		}
		catch (UnsupportedOperationException ignored) {
			// Non-POSIX filesystems are not supported by the deployment guide.
		}
		token = generated;
		return token;
	}
}
