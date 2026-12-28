package dev.dom.server.device;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.dom.server.audit.AuditService;
import dev.dom.server.auth.Tokens;
import dev.dom.server.common.ApiException;
import dev.dom.server.common.Versions;
import dev.dom.server.config.DomProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceService {

	private static final String DEVICE_COLUMNS = """
		id, name, platform, hostname, ssh_host, ssh_port, status,
		last_heartbeat_at, last_ip, agent_version, sandbox_supported, sandbox_checked_at,
		agent_update_status, agent_update_version, agent_update_error, agent_update_reported_at,
		created_at, os_info, hardware, software
		""";
	private static final Pattern AGENT_VERSION_PATTERN =
		Pattern.compile("^[0-9A-Za-z][0-9A-Za-z+._-]{0,63}$");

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
			SELECT id, name, platform, status, ssh_host, ssh_port, last_heartbeat_at
			FROM devices ORDER BY created_at
			""", (rs, rowNum) -> new DshDeviceView(
			UUID.fromString(rs.getString("id")),
			rs.getString("name"),
			rs.getString("platform"),
			rs.getString("status"),
			rs.getString("ssh_host"),
			rs.getInt("ssh_port"),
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
	public void recordHeartbeat(UUID deviceId, JsonObject metrics, String agentVersion, String ip) {
		recordHeartbeat(deviceId, metrics, agentVersion, ip, null);
	}

	@Transactional
	public void recordHeartbeat(UUID deviceId, JsonObject metrics, String agentVersion, String ip,
			JsonObject sandbox) {
		Instant now = Instant.now();
		if (metrics != null) {
			jdbc.update("""
				INSERT INTO device_metrics(device_id, collected_at, cpu_percent, cpu_per_core,
					mem_percent, memory, disk_percent, disks, uptime_seconds, gpu, services, power, warnings)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				""", deviceId.toString(), Timestamp.from(now),
				number(metrics, "cpu_percent"), jsonString(metrics, "cpu_per_core"),
				number(metrics, "mem_percent"), jsonString(metrics, "memory"),
				number(metrics, "disk_percent"), jsonString(metrics, "disks"),
				longNumber(metrics, "uptime_seconds"), jsonString(metrics, "gpu"),
				jsonString(metrics, "services"), jsonString(metrics, "power"),
				jsonString(metrics, "warnings"));
		}
		String normalizedVersion = agentVersion == null ? null : agentVersion.trim();
		if (normalizedVersion != null && (normalizedVersion.isEmpty()
				|| !AGENT_VERSION_PATTERN.matcher(normalizedVersion).matches())) {
			normalizedVersion = null;
		}
		jdbc.update("""
			UPDATE devices SET status = 'online', last_heartbeat_at = ?, last_ip = ?, updated_at = ?,
				agent_version = COALESCE(?, agent_version),
				sandbox_supported = CASE WHEN ? THEN ? ELSE sandbox_supported END,
				sandbox_checked_at = CASE WHEN ? THEN ? ELSE sandbox_checked_at END
			WHERE id = ?
			""", Timestamp.from(now), ip, Timestamp.from(now), normalizedVersion,
			sandbox != null, sandbox != null && bool(sandbox, "readonly_supported"),
			sandbox != null, Timestamp.from(now), deviceId.toString());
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

	public List<Map<String, Object>> metricsHistory(UUID deviceId, int limit) {
		int safeLimit = Math.max(1, Math.min(limit, 500));
		return jdbc.query("""
			SELECT collected_at, cpu_percent, cpu_per_core, mem_percent, memory, disk_percent,
			  disks, uptime_seconds, gpu, services, power, warnings
			FROM device_metrics WHERE device_id = ? ORDER BY collected_at DESC LIMIT ?
			""", (rs, rowNum) -> {
			return metric(rs);
		}, deviceId.toString(), safeLimit);
	}

	private DeviceView toView(ResultSet rs) throws SQLException {
		UUID deviceId = UUID.fromString(rs.getString("id"));
		String agentVersion = rs.getString("agent_version");
		String latestAgentVersion = latestAgentVersion();
		boolean agentUpdateAvailable = latestAgentVersion != null
			&& Versions.compare(agentVersion, latestAgentVersion) < 0;
		return new DeviceView(
			deviceId,
			rs.getString("name"),
			rs.getString("platform"),
			rs.getString("hostname"),
			rs.getString("ssh_host"),
			rs.getInt("ssh_port"),
			rs.getString("status"),
			instant(rs, "last_heartbeat_at"),
			rs.getString("last_ip"),
			agentVersion,
			rs.getObject("sandbox_supported") == null ? null : rs.getBoolean("sandbox_supported"),
			instant(rs, "sandbox_checked_at"),
			rs.getString("agent_update_status"),
			rs.getString("agent_update_version"),
			rs.getString("agent_update_error"),
			instant(rs, "agent_update_reported_at"),
			latestAgentVersion,
			agentUpdateAvailable,
			instant(rs, "created_at"),
			parseJson(rs.getString("os_info")),
			parseJson(rs.getString("hardware")),
			parseJson(rs.getString("software")),
			latestMetrics(deviceId));
	}

	private String latestAgentVersion() {
		List<String> versions = jdbc.query("""
			SELECT version FROM agent_update_packages ORDER BY created_at DESC LIMIT 1
			""", (rs, rowNum) -> rs.getString("version"));
		return versions.isEmpty() ? null : versions.getFirst();
	}

	private Map<String, Object> latestMetrics(UUID deviceId) {
		List<Map<String, Object>> rows = jdbc.query("""
			SELECT collected_at, cpu_percent, cpu_per_core, mem_percent, memory, disk_percent,
			  disks, uptime_seconds, gpu, services, power, warnings
			FROM device_metrics WHERE device_id = ? ORDER BY collected_at DESC LIMIT 1
			""", (rs, rowNum) -> {
			return metric(rs);
		}, deviceId.toString());
		if (!rows.isEmpty()) {
			return rows.getFirst();
		}
		List<Map<String, Object>> rolled = jdbc.query("""
			SELECT bucket_kind, bucket_start, cpu_avg, cpu_max, mem_avg, mem_max,
			  disk_avg, disk_max, samples
			FROM device_metric_rollups WHERE device_id = ?
			ORDER BY bucket_start DESC LIMIT 1
			""", (rs, rowNum) -> {
			Map<String, Object> metric = new LinkedHashMap<>();
			metric.put("collectedAt", instant(rs, "bucket_start").toString());
			metric.put("cpuPercent", number(rs, "cpu_avg"));
			metric.put("cpuMax", number(rs, "cpu_max"));
			metric.put("memPercent", number(rs, "mem_avg"));
			metric.put("memMax", number(rs, "mem_max"));
			metric.put("diskPercent", number(rs, "disk_avg"));
			metric.put("diskMax", number(rs, "disk_max"));
			metric.put("samples", rs.getInt("samples"));
			metric.put("bucketKind", rs.getString("bucket_kind"));
			metric.put("rolledUp", true);
			return metric;
		}, deviceId.toString());
		return rolled.isEmpty() ? null : rolled.getFirst();
	}

	private Map<String, Object> metric(ResultSet rs) throws SQLException {
		Map<String, Object> metric = new LinkedHashMap<>();
		metric.put("collectedAt", instant(rs, "collected_at").toString());
		metric.put("cpuPercent", number(rs, "cpu_percent"));
		metric.put("cpuPerCore", parseJson(rs.getString("cpu_per_core")));
		metric.put("memPercent", number(rs, "mem_percent"));
		metric.put("memory", parseJson(rs.getString("memory")));
		metric.put("diskPercent", number(rs, "disk_percent"));
		metric.put("disks", parseJson(rs.getString("disks")));
		metric.put("uptimeSeconds", longNumber(rs, "uptime_seconds"));
		metric.put("gpu", parseJson(rs.getString("gpu")));
		metric.put("services", parseJson(rs.getString("services")));
		metric.put("power", parseJson(rs.getString("power")));
		metric.put("warnings", parseJson(rs.getString("warnings")));
		return metric;
	}

	private Object parseJson(String json) {
		return json == null ? null : gson.fromJson(json, Object.class);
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

	private boolean bool(JsonObject object, String key) {
		if (object == null) {
			return false;
		}
		JsonElement element = object.get(key);
		return element != null && element.isJsonPrimitive() && element.getAsBoolean();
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
			String status, Instant lastHeartbeatAt, String lastIp, String agentVersion,
			Boolean sandboxSupported, Instant sandboxCheckedAt,
			String agentUpdateStatus, String agentUpdateVersion, String agentUpdateError,
			Instant agentUpdateReportedAt, String agentLatestVersion, boolean agentUpdateAvailable,
			Instant createdAt, Object osInfo, Object hardware, Object software,
			Map<String, Object> latestMetrics) {
	}

	public record DshDeviceView(UUID id, String name, String platform, String status, String sshHost,
			int sshPort, Instant lastHeartbeatAt) {
	}
}
