package dev.dom.server.capability;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.dom.server.audit.AuditService;
import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Generic lifecycle for resources created by successful capability operations.
 *
 * A capability manifest may declare a {@code resource} object, including how
 * to identify the resource, its expiry parameter, and a cleanup capability.
 * The server creates the resource after the original operation succeeds,
 * revokes/cleans it through a system-issued capability operation, and retries
 * failed cleanups.
 */
@Service
public class CapabilityResourceService {

	private static final Logger log = LoggerFactory.getLogger(CapabilityResourceService.class);
	private static final String RESOURCE_COLUMNS = """
		id, resource_type, resource_key, device_id, capability_key, capability_version,
		owner_type, owner_id, params, status, expires_at, origin_operation_id,
		cleanup_capability_key, cleanup_capability_version, cleanup_params,
		cleanup_attempts, next_cleanup_at, revoke_reason, created_at, updated_at,
		cleaned_at, revoked_at
		""";
	private static final Duration CLEANUP_RETRY_DELAY = Duration.ofSeconds(60);

	private final JdbcTemplate jdbc;
	private final Gson gson;
	private final CapabilityService capabilityService;
	private final CapabilityOperationService operationService;
	private final AuditService audit;
	private final TransactionTemplate transactionTemplate;

	public CapabilityResourceService(JdbcTemplate jdbc, Gson gson, CapabilityService capabilityService,
			CapabilityOperationService operationService, AuditService audit,
			TransactionTemplate transactionTemplate) {
		this.jdbc = jdbc;
		this.gson = gson;
		this.capabilityService = capabilityService;
		this.operationService = operationService;
		this.audit = audit;
		this.transactionTemplate = transactionTemplate;
	}

	public record ResourceView(
		UUID id,
		String resourceType,
		String resourceKey,
		UUID deviceId,
		String capabilityKey,
		String capabilityVersion,
		String ownerType,
		String ownerId,
		Map<String, Object> params,
		String status,
		Instant expiresAt,
		UUID originOperationId,
		String cleanupCapabilityKey,
		String cleanupCapabilityVersion,
		int cleanupAttempts,
		Instant nextCleanupAt,
		String revokeReason,
		Instant createdAt,
		Instant updatedAt,
		Instant cleanedAt,
		Instant revokedAt) {
	}

	private record ResourceRow(UUID id, String resourceType, String resourceKey, UUID deviceId,
			String capabilityKey, String capabilityVersion, String ownerType, String ownerId,
			String params, String status, Instant expiresAt, UUID originOperationId,
			String cleanupCapabilityKey, String cleanupCapabilityVersion, String cleanupParams,
			int cleanupAttempts, Instant nextCleanupAt, String revokeReason, Instant createdAt,
			Instant updatedAt, Instant cleanedAt, Instant revokedAt) {
	}

	@EventListener
	public void onOperationResult(CapabilityOperationResultEvent event) {
		if (event.resourceId() != null) {
			applyCleanupResult(event);
			return;
		}
		if (!event.success()) {
			return;
		}
		CapabilityOperationService.OperationView operation = operationService.getOperation(event.operationId());
		createResourceIfDeclared(operation);
	}

	@Transactional
	public ResourceView revoke(UUID resourceId, AuthPrincipal actor, String ip) {
		if (actor == null || (actor.kind() != AuthPrincipal.Kind.HUMAN
				&& actor.kind() != AuthPrincipal.Kind.MACHINE)) {
			throw ApiException.forbidden("forbidden", "当前身份不能撤销资源");
		}
		ResourceRow resource = lock(resourceId);
		if (resource == null) {
			throw ApiException.notFound("resource_not_found", "资源不存在");
		}
		if (actor.kind() == AuthPrincipal.Kind.MACHINE
				&& !("machine".equals(resource.ownerType()) && actor.id().toString().equals(resource.ownerId()))) {
			throw ApiException.notFound("resource_not_found", "资源不存在");
		}
		if (List.of("expired", "revoked", "cleaned").contains(resource.status())
				|| "cleanup_queued".equals(resource.status())) {
			return toView(resource);
		}
		String reason = actor.kind() == AuthPrincipal.Kind.MACHINE ? "machine" : "manual";
		Instant now = Instant.now();
		jdbc.update("""
			UPDATE capability_resources
			SET status = 'cleanup_queued', revoke_reason = ?, next_cleanup_at = NULL,
			    cleanup_attempts = cleanup_attempts + 1, updated_at = ?
			WHERE id = ? AND status IN ('active', 'cleanup_failed')
			""", reason, Timestamp.from(now), resourceId.toString());
		operationService.createSystemOperation(resource.deviceId(), resource.cleanupCapabilityKey(),
			resource.cleanupCapabilityVersion(), map(resource.cleanupParams()),
			"cleanup resource " + resource.resourceType() + ":" + resource.resourceKey(), resourceId);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("resourceType", resource.resourceType());
		details.put("resourceKey", resource.resourceKey());
		details.put("deviceId", resource.deviceId().toString());
		details.put("reason", reason);
		audit.log(actor.kind() == AuthPrincipal.Kind.MACHINE ? "machine" : "user",
			actor.id().toString(), "capability_resource.revoke_requested", "capability_resource",
			resourceId.toString(), details, ip);
		return get(resourceId);
	}

	@Transactional(readOnly = true)
	public List<ResourceView> listResources() {
		return jdbc.query("SELECT " + RESOURCE_COLUMNS
			+ " FROM capability_resources ORDER BY created_at DESC LIMIT 500",
			(rs, rowNum) -> toView(readRow(rs)));
	}

	@Transactional(readOnly = true)
	public List<ResourceView> listForMachine(UUID machineId) {
		return jdbc.query("SELECT " + RESOURCE_COLUMNS
			+ " FROM capability_resources WHERE owner_type = 'machine' AND owner_id = ?"
			+ " ORDER BY created_at DESC LIMIT 500",
			(rs, rowNum) -> toView(readRow(rs)), machineId.toString());
	}

	@Transactional(readOnly = true)
	public ResourceView get(UUID resourceId) {
		ResourceRow row = find(resourceId);
		if (row == null) {
			throw ApiException.notFound("resource_not_found", "资源不存在");
		}
		return toView(row);
	}

	@Transactional(readOnly = true)
	public ResourceView getForMachine(UUID resourceId, UUID machineId) {
		ResourceRow row = find(resourceId);
		if (row == null || !"machine".equals(row.ownerType())
				|| !machineId.toString().equals(row.ownerId())) {
			throw ApiException.notFound("resource_not_found", "资源不存在");
		}
		return toView(row);
	}

	@Scheduled(fixedDelay = 5000)
	public void cleanupDueResources() {
		Instant now = Instant.now();
		List<UUID> ids = jdbc.query("""
			SELECT id FROM capability_resources
			WHERE (status = 'active' AND expires_at IS NOT NULL AND expires_at <= ?)
			   OR (status = 'cleanup_failed' AND (next_cleanup_at IS NULL OR next_cleanup_at <= ?))
			ORDER BY COALESCE(expires_at, updated_at)
			LIMIT 50
			""", (rs, rowNum) -> UUID.fromString(rs.getString("id")), Timestamp.from(now),
			Timestamp.from(now));
		for (UUID id : ids) {
			try {
				transactionTemplate.executeWithoutResult(status -> startCleanup(id));
			}
			catch (Exception ex) {
				log.warn("Cannot schedule cleanup for resource {}: {}", id, ex.getMessage());
				markCleanupFailure(id, ex.getMessage());
			}
		}
	}

	private void startCleanup(UUID resourceId) {
		ResourceRow row = lock(resourceId);
		if (row == null) {
			return;
		}
		Instant now = Instant.now();
		boolean expired = "active".equals(row.status()) && row.expiresAt() != null
			&& !row.expiresAt().isAfter(now);
		boolean retry = "cleanup_failed".equals(row.status())
			&& (row.nextCleanupAt() == null || !row.nextCleanupAt().isAfter(now));
		if (!expired && !retry) {
			return;
		}
		String reason = expired ? "expired" : row.revokeReason();
		jdbc.update("""
			UPDATE capability_resources
			SET status = 'cleanup_queued', revoke_reason = ?, next_cleanup_at = NULL,
			    cleanup_attempts = cleanup_attempts + 1, updated_at = ?
			WHERE id = ? AND status IN ('active', 'cleanup_failed')
			""", reason, Timestamp.from(now), resourceId.toString());
		operationService.createSystemOperation(row.deviceId(), row.cleanupCapabilityKey(),
			row.cleanupCapabilityVersion(), map(row.cleanupParams()),
			"cleanup resource " + row.resourceType() + ":" + row.resourceKey(), resourceId);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("resourceType", row.resourceType());
		details.put("resourceKey", row.resourceKey());
		details.put("deviceId", row.deviceId().toString());
		details.put("reason", reason);
		audit.log("system", null, "capability_resource.cleanup_started", "capability_resource",
			resourceId.toString(), details, null);
	}

	private void markCleanupFailure(UUID resourceId, String error) {
		Instant now = Instant.now();
		jdbc.update("""
			UPDATE capability_resources
			SET status = 'cleanup_failed', next_cleanup_at = ?, updated_at = ?
			WHERE id = ? AND status IN ('active', 'cleanup_queued', 'cleanup_failed')
			""", Timestamp.from(now.plus(CLEANUP_RETRY_DELAY)), Timestamp.from(now),
			resourceId.toString());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("error", error == null ? "" : error);
		audit.log("system", null, "capability_resource.cleanup_schedule_failed",
			"capability_resource", resourceId.toString(), details, null);
	}

	private void createResourceIfDeclared(CapabilityOperationService.OperationView operation) {
		CapabilityService.CapabilityVersionView version;
		try {
			version = capabilityService.getVersion(operation.capabilityKey(), operation.capabilityVersion());
		}
		catch (ApiException ex) {
			return;
		}
		Object rawSpec = version.manifest() == null ? null : version.manifest().get("resource");
		if (!(rawSpec instanceof Map<?, ?> spec)) {
			return;
		}
		String type = stringValue(spec.get("type"), "resource.type");
		String idParam = stringValue(spec.get("idParam"), "resource.idParam");
		Object rawId = operation.params().get(idParam);
		if (rawId == null || String.valueOf(rawId).isBlank() || String.valueOf(rawId).length() > 128) {
			throw new IllegalStateException("Capability resource id parameter is missing: " + idParam);
		}
		String resourceKey = String.valueOf(rawId);
		Instant expiresAt = null;
		if (spec.get("expiresAtParam") instanceof String expiresAtParam && !expiresAtParam.isBlank()) {
			Object rawExpiry = operation.params().get(expiresAtParam);
			if (rawExpiry != null) {
				expiresAt = parseInstant(String.valueOf(rawExpiry));
			}
		}
		if (!(spec.get("cleanup") instanceof Map<?, ?> cleanup)) {
			throw new IllegalStateException("Capability resource cleanup spec is missing");
		}
		String cleanupKey = stringValue(cleanup.get("capabilityKey"), "resource.cleanup.capabilityKey");
		String cleanupVersion = stringValue(cleanup.get("capabilityVersion"),
			"resource.cleanup.capabilityVersion");
		if (!capabilityService.hasVersion(cleanupKey, cleanupVersion)) {
			throw new IllegalStateException("Cleanup capability version does not exist: "
				+ cleanupKey + "@" + cleanupVersion);
		}
		Map<String, Object> cleanupParams = new LinkedHashMap<>();
		if (cleanup.get("params") instanceof List<?> names) {
			for (Object name : names) {
				String field = String.valueOf(name);
				if (operation.params().containsKey(field)) {
					cleanupParams.put(field, operation.params().get(field));
				}
			}
		}
		Map<?, ?> result = operation.result() == null ? Map.of() : operation.result();
		Object rawData = result.get("data");
		Map<?, ?> data = rawData instanceof Map<?, ?> map ? map : Map.of();
		if (cleanup.get("paramsFromResult") instanceof Map<?, ?> mappings) {
			for (Map.Entry<?, ?> entry : mappings.entrySet()) {
				String target = String.valueOf(entry.getKey());
				String source = String.valueOf(entry.getValue());
				Object value = data.containsKey(source) ? data.get(source) : result.get(source);
				if (value instanceof Boolean) {
					cleanupParams.put(target, value);
				}
			}
		}
		ResourceRow existing = findResource(type, resourceKey, operation.deviceId());
		if (existing != null && operation.id().equals(existing.originOperationId())) {
			return;
		}
		Instant now = Instant.now();
		UUID id = UUID.randomUUID();
		if (existing != null) {
			id = existing.id();
			jdbc.update("""
				UPDATE capability_resources
				SET capability_key = ?, capability_version = ?, owner_type = ?, owner_id = ?,
				    params = ?, status = 'active', expires_at = ?, origin_operation_id = ?,
				    cleanup_capability_key = ?, cleanup_capability_version = ?, cleanup_params = ?,
				    cleanup_attempts = 0, next_cleanup_at = NULL, revoke_reason = NULL,
				    updated_at = ?, cleaned_at = NULL, revoked_at = NULL
				WHERE id = ?
				""", operation.capabilityKey(), operation.capabilityVersion(), operation.requesterType(),
				operation.requesterId(), json(operation.params()),
				expiresAt == null ? null : Timestamp.from(expiresAt), operation.id().toString(),
				cleanupKey, cleanupVersion, json(cleanupParams), Timestamp.from(now), id.toString());
		}
		else {
			jdbc.update("""
				INSERT INTO capability_resources(id, resource_type, resource_key, device_id,
					capability_key, capability_version, owner_type, owner_id, params, status,
					expires_at, origin_operation_id, cleanup_capability_key,
					cleanup_capability_version, cleanup_params, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'active', ?, ?, ?, ?, ?, ?, ?)
				""", id.toString(), type, resourceKey, operation.deviceId().toString(),
				operation.capabilityKey(), operation.capabilityVersion(), operation.requesterType(),
				operation.requesterId(), json(operation.params()),
				expiresAt == null ? null : Timestamp.from(expiresAt), operation.id().toString(),
				cleanupKey, cleanupVersion, json(cleanupParams), Timestamp.from(now),
				Timestamp.from(now));
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("resourceType", type);
		details.put("resourceKey", resourceKey);
		details.put("deviceId", operation.deviceId().toString());
		details.put("capabilityKey", operation.capabilityKey());
		details.put("cleanupCapabilityKey", cleanupKey);
		details.put("expiresAt", expiresAt == null ? null : expiresAt.toString());
		audit.log("system", null, "capability_resource.created", "capability_resource",
			id.toString(), details, null);
	}

	private void applyCleanupResult(CapabilityOperationResultEvent event) {
		ResourceRow resource = lock(event.resourceId());
		if (resource == null) {
			return;
		}
		Instant now = Instant.now();
		if (event.success()) {
			String terminal = "expired".equals(resource.revokeReason()) ? "expired" : "revoked";
			jdbc.update("""
				UPDATE capability_resources
				SET status = ?, cleaned_at = ?, revoked_at = ?, next_cleanup_at = NULL, updated_at = ?
				WHERE id = ?
				""", terminal, Timestamp.from(now), Timestamp.from(now), Timestamp.from(now),
				resource.id().toString());
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("resourceType", resource.resourceType());
			details.put("resourceKey", resource.resourceKey());
			details.put("deviceId", resource.deviceId().toString());
			details.put("reason", resource.revokeReason());
			audit.log("system", null, "capability_resource.cleaned", "capability_resource",
				resource.id().toString(), details, null);
		}
		else {
			Instant retryAt = now.plus(CLEANUP_RETRY_DELAY);
			jdbc.update("""
				UPDATE capability_resources
				SET status = 'cleanup_failed', next_cleanup_at = ?, updated_at = ?
				WHERE id = ?
				""", Timestamp.from(retryAt), Timestamp.from(now), resource.id().toString());
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("resourceType", resource.resourceType());
			details.put("resourceKey", resource.resourceKey());
			details.put("deviceId", resource.deviceId().toString());
			details.put("error", event.error() == null ? "" : event.error());
			audit.log("system", null, "capability_resource.cleanup_failed", "capability_resource",
				resource.id().toString(), details, null);
		}
	}

	private ResourceRow lock(UUID id) {
		List<ResourceRow> rows = jdbc.query("SELECT " + RESOURCE_COLUMNS
			+ " FROM capability_resources WHERE id = ? FOR UPDATE",
			(rs, rowNum) -> readRow(rs), id.toString());
		return rows.isEmpty() ? null : rows.getFirst();
	}

	private ResourceRow find(UUID id) {
		List<ResourceRow> rows = jdbc.query("SELECT " + RESOURCE_COLUMNS
			+ " FROM capability_resources WHERE id = ?",
			(rs, rowNum) -> readRow(rs), id.toString());
		return rows.isEmpty() ? null : rows.getFirst();
	}

	private ResourceRow findResource(String type, String key, UUID deviceId) {
		List<ResourceRow> rows = jdbc.query("SELECT " + RESOURCE_COLUMNS
			+ " FROM capability_resources WHERE resource_type = ? AND resource_key = ? AND device_id = ?",
			(rs, rowNum) -> readRow(rs), type, key, deviceId.toString());
		return rows.isEmpty() ? null : rows.getFirst();
	}

	private ResourceRow readRow(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new ResourceRow(UUID.fromString(rs.getString("id")), rs.getString("resource_type"),
			rs.getString("resource_key"), UUID.fromString(rs.getString("device_id")),
			rs.getString("capability_key"), rs.getString("capability_version"),
			rs.getString("owner_type"), rs.getString("owner_id"), rs.getString("params"),
			rs.getString("status"), instant(rs, "expires_at"),
			rs.getString("origin_operation_id") == null ? null
				: UUID.fromString(rs.getString("origin_operation_id")),
			rs.getString("cleanup_capability_key"), rs.getString("cleanup_capability_version"),
			rs.getString("cleanup_params"), rs.getInt("cleanup_attempts"),
			instant(rs, "next_cleanup_at"), rs.getString("revoke_reason"), instant(rs, "created_at"),
			instant(rs, "updated_at"), instant(rs, "cleaned_at"), instant(rs, "revoked_at"));
	}

	private ResourceView toView(ResourceRow row) {
		return new ResourceView(row.id(), row.resourceType(), row.resourceKey(), row.deviceId(),
			row.capabilityKey(), row.capabilityVersion(), row.ownerType(), row.ownerId(),
			map(row.params()), row.status(), row.expiresAt(), row.originOperationId(),
			row.cleanupCapabilityKey(), row.cleanupCapabilityVersion(), row.cleanupAttempts(),
			row.nextCleanupAt(), row.revokeReason(), row.createdAt(), row.updatedAt(),
			row.cleanedAt(), row.revokedAt());
	}

	private String json(Object value) {
		return gson.toJson(value == null ? Map.of() : value);
	}

	private Map<String, Object> map(String value) {
		if (value == null || value.isBlank()) {
			return Map.of();
		}
		return gson.fromJson(value, new TypeToken<Map<String, Object>>() { }.getType());
	}

	private Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private String stringValue(Object value, String field) {
		if (value == null || String.valueOf(value).isBlank()) {
			throw new IllegalStateException("Capability manifest field is missing: " + field);
		}
		return String.valueOf(value);
	}

	private Instant parseInstant(String value) {
		try {
			return OffsetDateTime.parse(value).toInstant();
		}
		catch (Exception ex) {
			throw new IllegalStateException("Invalid resource expiry time: " + value, ex);
		}
	}
}
