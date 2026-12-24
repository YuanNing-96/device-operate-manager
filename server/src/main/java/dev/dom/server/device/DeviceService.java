package dev.dom.server.device;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import dev.dom.server.audit.AuditService;
import dev.dom.server.auth.Tokens;
import dev.dom.server.common.ApiException;
import dev.dom.server.config.DomProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceService {

	private static final String DEVICE_COLUMNS = """
		id, name, platform, hostname, ssh_host, ssh_port, ssh_users, ssh_blocked_users, status,
		last_heartbeat_at, last_ip, agent_version, created_at, os_info, hardware, software
		""";
	private static final Pattern SSH_USER_PATTERN = Pattern.compile("^[A-Za-z0-9_.-]{1,64}$");
	private static final int MAX_SSH_USERS = 256;

	private final JdbcTemplate jdbc;
	private final Gson gson;
	private final AuditService audit;
	private final DomProperties properties;

	public DeviceService(JdbcTemplate jdbc, Gson gson, AuditService audit, DomProperties properties) {
		this.jdbc = jdbc;
		this.gson = gson;
		this.audit = audit;
		this.properties = properties;
	}

	public Optional<AuthenticatedDevice> authenticateDeviceToken(String rawToken) {
		if (rawToken == null || !rawToken.startsWith("dom_d_")) {
			return Optional.empty();
		}
		List<AuthenticatedDevice> rows = jdbc.query(
			"SELECT id, name FROM devices WHERE device_token_hash = ?",
			(rs, rowNum) -> new AuthenticatedDevice(UUID.fromString(rs.getString("id")), rs.getString("name")),
			Tokens.sha256Hex(rawToken));
		return rows.stream().findFirst();
	}

	public List<DeviceView> listDevices() {
		return jdbc.query("SELECT " + DEVICE_COLUMNS + " FROM devices ORDER BY created_at", (rs, rowNum) -> toView(rs));
	}

	public DeviceView getDevice(UUID id) {
		List<DeviceView> rows = jdbc.query("SELECT " + DEVICE_COLUMNS + " FROM devices WHERE id = ?",
			(rs, rowNum) -> toView(rs), id.toString());
		if (rows.isEmpty()) {
			throw ApiException.notFound("device_not_found", "设备不存在");
		}
		return rows.getFirst();
	}

	public List<DshDeviceView> listDshDevices() {
		return jdbc.query("""
			SELECT id, name, platform, status, ssh_host, ssh_port, ssh_users, ssh_blocked_users,
				last_heartbeat_at
			FROM devices ORDER BY created_at
			""", (rs, rowNum) -> new DshDeviceView(
			UUID.fromString(rs.getString("id")),
			rs.getString("name"),
			rs.getString("platform"),
			rs.getString("status"),
			rs.getString("ssh_host"),
			rs.getInt("ssh_port"),
			effectiveSshUsers(parseSshUsers(rs.getString("ssh_users")),
				parseBlockedUsers(rs.getString("ssh_blocked_users"))),
			instant(rs, "last_heartbeat_at")));
	}

	public void markOnline(UUID deviceId, String ip) {
		Instant now = Instant.now();
		jdbc.update("""
			UPDATE devices SET status = 'online', last_ip = ?, last_heartbeat_at = ?, updated_at = ?
			WHERE id = ?
			""", ip, Timestamp.from(now), Timestamp.from(now), deviceId.toString());
	}

	public void markOffline(UUID deviceId) {
		jdbc.update("UPDATE devices SET status = 'offline', updated_at = ? WHERE id = ?",
			Timestamp.from(Instant.now()), deviceId.toString());
	}

	@Transactional
	public void recordHeartbeat(UUID deviceId, JsonObject metrics, JsonElement sshUsers, String ip) {
		Instant now = Instant.now();
		if (metrics != null) {
			jdbc.update("""
				INSERT INTO device_metrics(device_id, collected_at, cpu_percent, mem_percent, disk_percent,
					uptime_seconds, gpu, services)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?)
				""", deviceId.toString(), Timestamp.from(now),
				number(metrics, "cpu_percent"), number(metrics, "mem_percent"), number(metrics, "disk_percent"),
				longNumber(metrics, "uptime_seconds"), jsonString(metrics, "gpu"), jsonString(metrics, "services"));
		}
		jdbc.update("""
			UPDATE devices SET status = 'online', last_heartbeat_at = ?, last_ip = ?, updated_at = ?
			WHERE id = ?
			""", Timestamp.from(now), ip, Timestamp.from(now), deviceId.toString());
		String sshUsersJson = sanitizeSshUsers(sshUsers);
		if (sshUsersJson != null) {
			jdbc.update("UPDATE devices SET ssh_users = ?, updated_at = ? WHERE id = ?",
				sshUsersJson, Timestamp.from(now), deviceId.toString());
		}
	}

	@Transactional
	public void recordInventory(UUID deviceId, JsonObject payload) {
		Instant now = Instant.now();
		jdbc.update("""
			UPDATE devices
			SET os_info = COALESCE(?, os_info),
			    hardware = COALESCE(?, hardware),
			    software = COALESCE(?, software),
			    updated_at = ?
			WHERE id = ?
			""", jsonString(payload, "os_info"), jsonString(payload, "hardware"), jsonString(payload, "software"),
			Timestamp.from(now), deviceId.toString());
	}

	public void updateDevice(UUID deviceId, DeviceUpdate update, UUID actorId, String actorName) {
		if (update == null || (update.name() == null && update.sshHost() == null
				&& update.sshPort() == null)) {
			throw ApiException.badRequest("empty_update", "没有可更新的字段");
		}
		List<String> assignments = new ArrayList<>();
		List<Object> params = new ArrayList<>();
		Map<String, Object> auditDetails = new LinkedHashMap<>();
		if (update.name() != null) {
			String name = update.name().trim();
			if (name.isEmpty() || name.length() > 128) {
				throw ApiException.badRequest("invalid_name", "设备名称长度必须为 1–128");
			}
			assignments.add("name = ?");
			params.add(name);
			auditDetails.put("name", name);
		}
		if (update.sshHost() != null) {
			String host = update.sshHost().trim();
			if (host.length() > 255) {
				throw ApiException.badRequest("invalid_ssh_host", "SSH 主机名过长");
			}
			assignments.add("ssh_host = ?");
			params.add(host.isEmpty() ? null : host);
			auditDetails.put("sshHost", host);
		}
		if (update.sshPort() != null) {
			if (update.sshPort() < 1 || update.sshPort() > 65535) {
				throw ApiException.badRequest("invalid_ssh_port", "SSH 端口必须在 1–65535");
			}
			assignments.add("ssh_port = ?");
			params.add(update.sshPort());
			auditDetails.put("sshPort", update.sshPort());
		}
		assignments.add("updated_at = ?");
		params.add(Timestamp.from(Instant.now()));
		params.add(deviceId.toString());
		int updated = jdbc.update("UPDATE devices SET " + String.join(", ", assignments) + " WHERE id = ?",
			params.toArray());
		if (updated == 0) {
			throw ApiException.notFound("device_not_found", "设备不存在");
		}
		audit.log("user", actorId == null ? null : actorId.toString(), "device.updated", "device",
			deviceId.toString(), auditDetails, null);
	}

	@Transactional
	public DeviceView updateSshBlockedUsers(UUID deviceId, List<String> users, UUID actorId) {
		if (users == null) {
			throw ApiException.badRequest("invalid_ssh_blocked_users", "SSH 禁止名单不能为空");
		}
		if (users.size() > MAX_SSH_USERS) {
			throw ApiException.badRequest("too_many_ssh_blocked_users", "SSH 禁止名单用户过多");
		}
		LinkedHashSet<String> normalized = new LinkedHashSet<>();
		for (String value : users) {
			if (value == null) {
				throw ApiException.badRequest("invalid_ssh_user", "SSH 用户名无效");
			}
			String user = value.trim();
			if (user.isEmpty() || !SSH_USER_PATTERN.matcher(user).matches()
					|| ".".equals(user) || "..".equals(user)) {
				throw ApiException.badRequest("invalid_ssh_user", "SSH 用户名无效");
			}
			normalized.add(user);
		}
		List<String> stored = normalized.stream().sorted().toList();
		int updated = jdbc.update("UPDATE devices SET ssh_blocked_users = ?, updated_at = ? WHERE id = ?",
			gson.toJson(stored), Timestamp.from(Instant.now()), deviceId.toString());
		if (updated == 0) {
			throw ApiException.notFound("device_not_found", "设备不存在");
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("sshBlockedUsers", stored);
		audit.log("user", actorId == null ? null : actorId.toString(),
			"device.ssh_blocked_users.updated", "device", deviceId.toString(), details, null);
		return getDevice(deviceId);
	}

	public boolean isSshUserBlocked(UUID deviceId, String sshUser) {
		if (sshUser == null || sshUser.isBlank()) {
			return false;
		}
		List<String> rows = jdbc.query("SELECT ssh_blocked_users FROM devices WHERE id = ?",
			(rs, rowNum) -> rs.getString("ssh_blocked_users"), deviceId.toString());
		return !rows.isEmpty() && parseBlockedUsers(rows.getFirst()).contains(sshUser);
	}

	public List<Map<String, Object>> metricsHistory(UUID deviceId, int limit) {
		int safeLimit = Math.max(1, Math.min(limit, 500));
		return jdbc.query("""
			SELECT collected_at, cpu_percent, mem_percent, disk_percent, uptime_seconds, gpu, services
			FROM device_metrics WHERE device_id = ? ORDER BY collected_at DESC LIMIT ?
			""", (rs, rowNum) -> {
			Map<String, Object> metric = new LinkedHashMap<>();
			metric.put("collectedAt", instant(rs, "collected_at").toString());
			metric.put("cpuPercent", number(rs, "cpu_percent"));
			metric.put("memPercent", number(rs, "mem_percent"));
			metric.put("diskPercent", number(rs, "disk_percent"));
			metric.put("uptimeSeconds", longNumber(rs, "uptime_seconds"));
			metric.put("gpu", parseJson(rs.getString("gpu")));
			metric.put("services", parseJson(rs.getString("services")));
			return metric;
		}, deviceId.toString(), safeLimit);
	}

	private DeviceView toView(ResultSet rs) throws SQLException {
		UUID deviceId = UUID.fromString(rs.getString("id"));
		List<SshUserView> sshUsers = parseSshUsers(rs.getString("ssh_users"));
		List<String> sshBlockedUsers = parseBlockedUsers(rs.getString("ssh_blocked_users"));
		return new DeviceView(
			deviceId,
			rs.getString("name"),
			rs.getString("platform"),
			rs.getString("hostname"),
			rs.getString("ssh_host"),
			rs.getInt("ssh_port"),
			sshUsers,
			effectiveSshUsers(sshUsers, sshBlockedUsers),
			sshBlockedUsers,
			rs.getString("status"),
			instant(rs, "last_heartbeat_at"),
			rs.getString("last_ip"),
			rs.getString("agent_version"),
			instant(rs, "created_at"),
			parseJson(rs.getString("os_info")),
			parseJson(rs.getString("hardware")),
			parseJson(rs.getString("software")),
			latestMetrics(deviceId));
	}

	private Map<String, Object> latestMetrics(UUID deviceId) {
		List<Map<String, Object>> rows = jdbc.query("""
			SELECT collected_at, cpu_percent, mem_percent, disk_percent, uptime_seconds, gpu, services
			FROM device_metrics WHERE device_id = ? ORDER BY collected_at DESC LIMIT 1
			""", (rs, rowNum) -> {
			Map<String, Object> metric = new LinkedHashMap<>();
			metric.put("collectedAt", instant(rs, "collected_at").toString());
			metric.put("cpuPercent", number(rs, "cpu_percent"));
			metric.put("memPercent", number(rs, "mem_percent"));
			metric.put("diskPercent", number(rs, "disk_percent"));
			metric.put("uptimeSeconds", longNumber(rs, "uptime_seconds"));
			metric.put("gpu", parseJson(rs.getString("gpu")));
			metric.put("services", parseJson(rs.getString("services")));
			return metric;
		}, deviceId.toString());
		return rows.isEmpty() ? null : rows.getFirst();
	}

	private Object parseJson(String json) {
		return json == null ? null : gson.fromJson(json, Object.class);
	}

	private String sanitizeSshUsers(JsonElement element) {
		if (element == null || element.isJsonNull()) {
			return null;
		}
		if (!element.isJsonArray()) {
			return null;
		}
		List<SshUserView> users = new ArrayList<>();
		for (JsonElement item : element.getAsJsonArray()) {
			if (!item.isJsonObject() || users.size() >= MAX_SSH_USERS) {
				continue;
			}
			JsonObject object = item.getAsJsonObject();
			String username = stringValue(object, "username");
			if (username == null || username.isBlank() || !SSH_USER_PATTERN.matcher(username).matches()
					|| ".".equals(username) || "..".equals(username)) {
				continue;
			}
			Integer uid = intValue(object, "uid");
			boolean allowed = booleanValue(object, "allowed");
			users.add(new SshUserView(username, uid == null ? -1 : uid,
				stringValue(object, "home"), stringValue(object, "shell"), allowed));
		}
		return gson.toJson(users);
	}

	private String stringValue(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
	}

	private Integer intValue(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
			? value.getAsInt() : null;
	}

	private boolean booleanValue(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
			&& value.getAsBoolean();
	}

	private List<SshUserView> parseSshUsers(String json) {
		if (json == null || json.isBlank()) {
			return List.of();
		}
		try {
			List<SshUserView> rows = gson.fromJson(json,
				new TypeToken<List<SshUserView>>() { }.getType());
			return rows == null ? List.of() : List.copyOf(rows);
		}
		catch (RuntimeException ex) {
			return List.of();
		}
	}

	private List<String> parseBlockedUsers(String json) {
		if (json == null || json.isBlank()) {
			return List.of();
		}
		try {
			List<String> rows = gson.fromJson(json, new TypeToken<List<String>>() { }.getType());
			if (rows == null) {
				return List.of();
			}
			return rows.stream().filter(value -> value != null && !value.isBlank()).distinct().toList();
		}
		catch (RuntimeException ex) {
			return List.of();
		}
	}

	private List<String> effectiveSshUsers(List<SshUserView> users, List<String> blocked) {
		Set<String> blockedSet = Set.copyOf(blocked);
		LinkedHashSet<String> allowed = new LinkedHashSet<>();
		for (SshUserView user : users) {
			if (user.allowed() && !blockedSet.contains(user.username())) {
				allowed.add(user.username());
			}
		}
		return List.copyOf(allowed);
	}

	private String jsonString(JsonObject object, String key) {
		if (object == null) {
			return null;
		}
		JsonElement element = object.get(key);
		return element == null || element.isJsonNull() ? null : gson.toJson(element);
	}

	private Double number(JsonObject object, String key) {
		if (object == null) {
			return null;
		}
		JsonElement element = object.get(key);
		return element == null || element.isJsonNull() ? null : element.getAsDouble();
	}

	private Long longNumber(JsonObject object, String key) {
		if (object == null) {
			return null;
		}
		JsonElement element = object.get(key);
		return element == null || element.isJsonNull() ? null : element.getAsLong();
	}

	private static Double number(ResultSet rs, String column) throws SQLException {
		Object value = rs.getObject(column);
		return value == null ? null : ((Number) value).doubleValue();
	}

	private static Long longNumber(ResultSet rs, String column) throws SQLException {
		Object value = rs.getObject(column);
		return value == null ? null : ((Number) value).longValue();
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	public record AuthenticatedDevice(UUID id, String name) {
	}

	public record DeviceUpdate(String name, String sshHost, Integer sshPort) {
	}

	public record DeviceView(UUID id, String name, String platform, String hostname, String sshHost, int sshPort,
			List<SshUserView> sshUsers, List<String> sshAllowedUsers, List<String> sshBlockedUsers,
			String status, Instant lastHeartbeatAt, String lastIp, String agentVersion,
			Instant createdAt, Object osInfo, Object hardware, Object software,
			Map<String, Object> latestMetrics) {
	}

	public record DshDeviceView(UUID id, String name, String platform, String status, String sshHost,
			int sshPort, List<String> sshAllowedUsers, Instant lastHeartbeatAt) {
	}

	public record SshUserView(String username, int uid, String home, String shell, boolean allowed) {
	}
}
