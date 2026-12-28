package dev.dom.server.audit;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AuditService {

	private final JdbcTemplate jdbc;
	private final Gson gson;

	public AuditService(JdbcTemplate jdbc, Gson gson) {
		this.jdbc = jdbc;
		this.gson = gson;
	}

	public void log(String actorType, String actorId, String action, String targetType,
			String targetId, Map<String, Object> details, String ip) {
		jdbc.update("""
			INSERT INTO audit_logs(actor_type, actor_id, action, target_type, target_id, details, ip, occurred_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?)
			""", actorType, actorId, action, targetType, targetId,
			details == null ? null : gson.toJson(details), ip, Timestamp.from(Instant.now()));
	}

	public List<Map<String, Object>> list(int limit) {
		int capped = Math.max(1, Math.min(limit, 500));
		return jdbc.query("""
			SELECT id, actor_type, actor_id, action, target_type, target_id, details, ip, occurred_at
			FROM audit_logs ORDER BY id DESC LIMIT ?
			""", (rs, rowNum) -> {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", rs.getLong("id"));
			row.put("actorType", rs.getString("actor_type"));
			row.put("actorId", rs.getString("actor_id"));
			row.put("action", rs.getString("action"));
			row.put("targetType", rs.getString("target_type"));
			row.put("targetId", rs.getString("target_id"));
			row.put("ip", rs.getString("ip"));
			String details = rs.getString("details");
			row.put("details", details == null ? null : gson.fromJson(details, Map.class));
			row.put("occurredAt", rs.getTimestamp("occurred_at").toInstant().toString());
			return row;
		}, capped);
	}
}
