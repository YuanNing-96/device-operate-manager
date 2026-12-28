package dev.dom.server.tools;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public final class PasswordResetCli {

	private static final String PASSWORD_ALPHABET =
		"ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
	private static final int PASSWORD_LENGTH = 20;
	private static final SecureRandom RANDOM = new SecureRandom();

	private PasswordResetCli() {
	}

	public static int run(String[] args) {
		if (args.length != 2 || args[1].isBlank()) {
			System.err.println("用法: java -jar dom-server.jar reset-password <username>");
			return 2;
		}
		String username = args[1];
		String url = env("DOM_DB_URL",
			"jdbc:mysql://127.0.0.1:3307/dom?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
				+ "&allowPublicKeyRetrieval=true&useSSL=false&rewriteBatchedStatements=true");
		String user = env("DOM_DB_USER", "dom");
		String password = env("DOM_DB_PASSWORD", "");

		try (Connection connection = DriverManager.getConnection(url, user, password)) {
			connection.setAutoCommit(false);
			try {
				UUID userId = findUser(connection, username);
				if (userId == null) {
					connection.rollback();
					System.err.println("用户不存在: " + username);
					return 1;
				}
				String newPassword = generatePassword();
				String passwordHash = new BCryptPasswordEncoder().encode(newPassword);
				Instant now = Instant.now();

				try (PreparedStatement update = connection.prepareStatement("""
					UPDATE users
					SET password_hash = ?, totp_secret = NULL, totp_enabled = 0
					WHERE id = ?
					""")) {
					update.setString(1, passwordHash);
					update.setString(2, userId.toString());
					update.executeUpdate();
				}

				int sessionsRevoked;
				try (PreparedStatement update = connection.prepareStatement("""
					UPDATE client_sessions SET revoked_at = ?
					WHERE user_id = ? AND revoked_at IS NULL
					""")) {
					update.setTimestamp(1, Timestamp.from(now));
					update.setString(2, userId.toString());
					sessionsRevoked = update.executeUpdate();
				}

				try (PreparedStatement audit = connection.prepareStatement("""
					INSERT INTO audit_logs(actor_type, actor_id, action, target_type, target_id, details, occurred_at)
					VALUES ('system', 'reset-password-cli', 'auth.password_reset', 'user', ?, ?, ?)
					""")) {
					audit.setString(1, userId.toString());
					audit.setString(2, "{\"source\":\"cli\",\"sessionsRevoked\":" + sessionsRevoked + "}");
					audit.setTimestamp(3, Timestamp.from(now));
					audit.executeUpdate();
				}

				connection.commit();
				System.out.println("已重置用户 " + username + " 的密码并关闭两步验证。");
				System.out.println("新密码（仅显示这一次，请立即登录并修改）：");
				System.out.println(newPassword);
				System.out.println("已撤销已有会话数: " + sessionsRevoked);
				return 0;
			} catch (SQLException ex) {
				connection.rollback();
				throw ex;
			}
		} catch (SQLException ex) {
			System.err.println("密码重置失败: " + ex.getMessage());
			return 1;
		}
	}

	private static UUID findUser(Connection connection, String username) throws SQLException {
		try (PreparedStatement query = connection.prepareStatement(
			"SELECT id FROM users WHERE username = ?")) {
			query.setString(1, username);
			try (ResultSet rs = query.executeQuery()) {
				if (!rs.next()) {
					return null;
				}
				return UUID.fromString(rs.getString(1));
			}
		}
	}

	private static String generatePassword() {
		StringBuilder result = new StringBuilder(PASSWORD_LENGTH);
		for (int i = 0; i < PASSWORD_LENGTH; i++) {
			result.append(PASSWORD_ALPHABET.charAt(RANDOM.nextInt(PASSWORD_ALPHABET.length())));
		}
		return result.toString();
	}

	private static String env(String name, String defaultValue) {
		String value = System.getenv(name);
		return value == null ? defaultValue : value;
	}
}
