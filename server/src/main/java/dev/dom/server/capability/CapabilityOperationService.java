package dev.dom.server.capability;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.TreeMap;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import dev.dom.server.agent.AgentConnectionRegistry;
import dev.dom.server.audit.AuditService;
import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.common.ApiException;
import dev.dom.server.config.DomProperties;
import dev.dom.server.ntfy.NtfyPublisher;
import dev.dom.server.realtime.RealtimeEventPublisher;
import dev.dom.server.signing.CanonicalJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CapabilityOperationService {

	private static final Logger log = LoggerFactory.getLogger(CapabilityOperationService.class);
	private static final long MAX_TIME_CONSENT_SECONDS = Duration.ofDays(30).toSeconds();
	private static final String OPERATION_COLUMNS = """
		id, requester_type, requester_id, device_id, capability_key, capability_version,
		params, params_hash, purpose, status, approval_mode, consent_id, decided_by,
		decided_at, decision_note, result, error_text, finished_at, resource_id, expires_at,
		created_at, updated_at
		""";
	private static final String CONSENT_COLUMNS = """
		id, subject_type, subject_id, device_id, capability_key, capability_version,
		params, params_hash, mode, expires_at, status, created_by, created_at,
		updated_at, revoked_by, revoked_at, note
		""";

	private final JdbcTemplate jdbc;
	private final Gson gson;
	private final AuditService audit;
	private final CapabilityService capabilityService;
	private final CapabilityPermitService permitService;
	private final AgentConnectionRegistry registry;
	private final DomProperties properties;
	private final ApplicationEventPublisher eventPublisher;
	private final CapabilityResultConfigService resultConfigService;
	private final NtfyPublisher ntfyPublisher;
	private final RealtimeEventPublisher realtimePublisher;

	public CapabilityOperationService(JdbcTemplate jdbc, Gson gson, AuditService audit,
			CapabilityService capabilityService, CapabilityPermitService permitService,
			AgentConnectionRegistry registry, DomProperties properties,
			ApplicationEventPublisher eventPublisher, CapabilityResultConfigService resultConfigService,
			NtfyPublisher ntfyPublisher, RealtimeEventPublisher realtimePublisher) {
		this.jdbc = jdbc;
		this.gson = gson;
		this.audit = audit;
		this.capabilityService = capabilityService;
		this.permitService = permitService;
		this.registry = registry;
		this.properties = properties;
		this.eventPublisher = eventPublisher;
		this.resultConfigService = resultConfigService;
		this.ntfyPublisher = ntfyPublisher;
		this.realtimePublisher = realtimePublisher;
	}

	public record OperationCreateRequest(
		UUID deviceId,
		String capabilityKey,
		String capabilityVersion,
		Map<String, Object> params,
		String purpose) {
	}

	public record ApprovalRequest(String mode, Long ttlSeconds, String note) {
	}

	public record RejectRequest(String note) {
	}

	public record OperationView(
		UUID id,
		String requesterType,
		String requesterId,
		UUID deviceId,
		String capabilityKey,
		String capabilityVersion,
		Map<String, Object> params,
		String purpose,
		String status,
		String approvalMode,
		UUID consentId,
		UUID resourceId,
		Instant expiresAt,
		UUID decidedBy,
		Instant decidedAt,
		String decisionNote,
		Map<String, Object> result,
		String error,
		Instant finishedAt,
		Instant createdAt,
		Instant updatedAt,
		List<String> warnings) {
	}

	public record ConsentView(
		UUID id,
		String subjectType,
		String subjectId,
		UUID deviceId,
		String capabilityKey,
		String capabilityVersion,
		Map<String, Object> params,
		String mode,
		Instant expiresAt,
		String status,
		UUID createdBy,
		Instant createdAt,
		UUID revokedBy,
		Instant revokedAt,
		String note) {
	}

	@Transactional
	public OperationView createHumanOperation(OperationCreateRequest request, AuthPrincipal principal) {
		requireKind(principal, AuthPrincipal.Kind.HUMAN);
		OperationInput input = validateInput(request);
		capabilityService.authorize(input.deviceId(), input.capabilityKey(), input.capabilityVersion(),
			input.params());
		Instant now = Instant.now();
		UUID id = UUID.randomUUID();
		insertOperation(id, "human", principal.id().toString(), input, "direct", "queued", null,
			principal.id(), now, "direct execution", null);
		Map<String, Object> details = operationDetails(input, "queued", "direct");
		audit(principal, "capability_operation.direct_queued", "capability_operation", id.toString(), details);
		OperationView view = getOperation(id);
		broadcastOperation(view);
		return view;
	}

	@Transactional
	public OperationView createDshOperation(OperationCreateRequest request, AuthPrincipal principal) {
		requireKind(principal, AuthPrincipal.Kind.DSH);
		OperationInput input = validateInput(request);
		CapabilityService.EffectiveCapabilityView capability = capabilityService.authorize(
			input.deviceId(), input.capabilityKey(), input.capabilityVersion(),
			input.params());
		Instant now = Instant.now();
		UUID id = UUID.randomUUID();
		List<String> warnings = operationWarnings(input.deviceId(), capability, input.params());
		ConsentView consent = warnings.isEmpty() ? findMatchingConsent("dsh",
			principal.id().toString(), input.deviceId(), input.capabilityKey(),
			input.capabilityVersion(), input.paramsHash(), now) : null;
		if (consent != null) {
			insertOperation(id, "dsh", principal.id().toString(), input, consent.mode(), "queued",
				consent.id(), null, now, "auto-approved by consent", null);
			Map<String, Object> details = operationDetails(input, "queued", consent.mode());
			details.put("consentId", consent.id().toString());
			if (!warnings.isEmpty()) {
				details.put("warnings", warnings);
			}
			audit(principal, "capability_operation.auto_queued", "capability_operation", id.toString(), details);
		} else {
			insertOperation(id, "dsh", principal.id().toString(), input, null, "pending", null,
				null, null, null, null);
			Map<String, Object> details = operationDetails(input, "pending", null);
			if (!warnings.isEmpty()) {
				details.put("warnings", warnings);
			}
			audit(principal, "capability_operation.requested", "capability_operation", id.toString(), details);
			String deviceName = jdbc.queryForObject("SELECT name FROM devices WHERE id = ?", String.class,
				input.deviceId().toString());
			if (deviceName == null || deviceName.isBlank()) {
				deviceName = "未知设备";
			}
			Object manifestName = capability.manifest().get("name");
			String capabilityName = manifestName instanceof String name && !name.isBlank()
				? name : input.capabilityKey();
			ntfyPublisher.publishPendingApproval(id, deviceName, input.capabilityKey(),
				capabilityName, request.purpose(), principal.name());
		}
		OperationView view = getOperation(id);
		broadcastOperation(view);
		return view;
	}

	/**
	 * Creates a queued operation for a server-managed lifecycle task (for
	 * example removing an expired resource). It bypasses group/device policies
	 * and approvals but still requires a signed capability package and
	 * validates the capability's input schema.
	 */
	@Transactional
	public OperationView createSystemOperation(UUID deviceId, String capabilityKey,
			String capabilityVersion, Map<String, Object> params, String purpose, UUID resourceId) {
		OperationInput input = validateInput(new OperationCreateRequest(deviceId, capabilityKey,
			capabilityVersion, params, purpose));
		CapabilityService.CapabilityVersionView version = capabilityService.getVersion(
			input.capabilityKey(), input.capabilityVersion());
		if (version.signature() == null || version.packageSha512() == null) {
			throw ApiException.conflict("capability_package_unsigned", "系统操作只能执行已签名的能力包");
		}
		CapabilityInputSchema.validate(version.manifest(), input.params());
		Integer deviceCount = jdbc.queryForObject("SELECT COUNT(*) FROM devices WHERE id = ?",
			Integer.class, deviceId.toString());
		if (deviceCount == null || deviceCount == 0) {
			throw ApiException.notFound("device_not_found", "设备不存在");
		}
		UUID id = UUID.randomUUID();
		insertOperation(id, "system", resourceId == null ? "system" : resourceId.toString(), input,
			"system", "queued", null, null, null, "system cleanup", resourceId);
		Map<String, Object> details = operationDetails(input, "queued", "system");
		details.put("resourceId", resourceId == null ? null : resourceId.toString());
		audit.log("system", null, "capability_operation.system_queued", "capability_operation",
			id.toString(), details, null);
		OperationView view = getOperation(id);
		broadcastOperation(view);
		return view;
	}

	@Transactional(readOnly = true)
	public long pendingCount() {
		Long count = jdbc.queryForObject(
			"SELECT COUNT(*) FROM capability_operations WHERE status = 'pending'", Long.class);
		return count == null ? 0 : count;
	}

	@Transactional(readOnly = true)
	public OperationView getOperation(UUID id) {
		List<OperationView> rows = jdbc.query("SELECT " + OPERATION_COLUMNS
			+ " FROM capability_operations WHERE id = ?", (rs, rowNum) -> operationView(rs), id.toString());
		if (rows.isEmpty()) {
			throw ApiException.notFound("operation_not_found", "操作单不存在");
		}
		return rows.getFirst();
	}

	@Transactional(readOnly = true)
	public List<OperationView> listOperations() {
		return jdbc.query("SELECT " + OPERATION_COLUMNS
			+ " FROM capability_operations ORDER BY created_at DESC", (rs, rowNum) -> operationView(rs));
	}

	@Transactional(readOnly = true)
	public List<OperationView> listDshOperations(AuthPrincipal principal) {
		requireKind(principal, AuthPrincipal.Kind.DSH);
		List<OperationView> rows = jdbc.query("SELECT " + OPERATION_COLUMNS
			+ " FROM capability_operations WHERE requester_type = 'dsh' AND requester_id = ?"
			+ " ORDER BY created_at DESC", (rs, rowNum) -> operationView(rs), principal.id().toString());
		return rows.stream().map(this::dshView).toList();
	}

	@Transactional(readOnly = true)
	public OperationView getDshOperation(UUID id, AuthPrincipal principal) {
		requireKind(principal, AuthPrincipal.Kind.DSH);
		OperationView operation = getOperation(id);
		if (!"dsh".equals(operation.requesterType())
				|| !principal.id().toString().equals(operation.requesterId())) {
			throw ApiException.notFound("operation_not_found", "操作单不存在");
		}
		return dshView(operation);
	}

	@Transactional
	public void sendQueued(UUID deviceId) {
		if (deviceId == null) {
			return;
		}
		List<UUID> ids = jdbc.query("""
			SELECT id FROM capability_operations
			WHERE device_id = ? AND status = 'queued' ORDER BY created_at
			""", (rs, rowNum) -> UUID.fromString(rs.getString("id")), deviceId.toString());
		for (UUID id : ids) {
			sendOperation(id);
		}
	}

	@Scheduled(fixedDelay = 5000)
	public void retryQueued() {
		List<UUID> ids = jdbc.query("""
			SELECT id FROM capability_operations WHERE status = 'queued' ORDER BY created_at
			""", (rs, rowNum) -> UUID.fromString(rs.getString("id")));
		for (UUID id : ids) {
			try {
				OperationView operation = getOperation(id);
				if (registry.isOnline(operation.deviceId())) {
					sendOperation(id);
				}
			}
			catch (Exception ex) {
				log.warn("Cannot retry capability operation {}: {}", id, ex.getMessage());
			}
		}
	}

	@Scheduled(fixedDelay = 5000)
	public void expirePending() {
		Instant now = Instant.now();
		List<UUID> ids = jdbc.query("""
			SELECT id FROM capability_operations
			WHERE status = 'pending' AND expires_at IS NOT NULL AND expires_at <= ?
			""", (rs, rowNum) -> UUID.fromString(rs.getString("id")), Timestamp.from(now));
		for (UUID id : ids) {
			int updated = jdbc.update("""
				UPDATE capability_operations SET status = 'expired', updated_at = ?
				WHERE id = ? AND status = 'pending'
				""", Timestamp.from(now), id.toString());
			if (updated == 1) {
				audit.log("system", null, "capability_operation.expired", "capability_operation",
					id.toString(), Map.of(), null);
				broadcastOperation(getOperation(id));
			}
		}
	}

	@Transactional
	public void handleResult(UUID deviceId, JsonObject payload) {
		if (!payload.has("operation_id") || payload.get("operation_id").isJsonNull()) {
			log.warn("Agent {} sent a capability result without operation_id", deviceId);
			return;
		}
		UUID operationId;
		try {
			operationId = UUID.fromString(payload.get("operation_id").getAsString());
		}
		catch (IllegalArgumentException ex) {
			log.warn("Agent {} sent an invalid capability operation id", deviceId);
			return;
		}
		OperationView operation = getOperation(operationId);
		if (!operation.deviceId().equals(deviceId)) {
			log.warn("Capability operation {} belongs to {}, not {}", operationId, operation.deviceId(), deviceId);
			return;
		}
		if (!"queued".equals(operation.status())) {
			log.info("Ignoring duplicate capability result for {} (already {})", operationId,
				operation.status());
			return;
		}
		boolean success = payload.has("status") && !payload.get("status").isJsonNull()
			&& "ok".equals(payload.get("status").getAsString());
		String resultJson = null;
		String error = null;
		if (payload.has("detail") && !payload.get("detail").isJsonNull()) {
			resultJson = gson.toJson(payload.get("detail"));
		}
		if (payload.has("error") && !payload.get("error").isJsonNull()) {
			error = payload.get("error").getAsString();
		}
		Instant now = Instant.now();
		int updated = jdbc.update("""
			UPDATE capability_operations
			SET status = ?, result = ?, error_text = ?, finished_at = ?, updated_at = ?
			WHERE id = ? AND status = 'queued'
			""", success ? "succeeded" : "failed", resultJson, error, Timestamp.from(now),
			Timestamp.from(now), operationId.toString());
		if (updated == 0) {
			return;
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("status", success ? "succeeded" : "failed");
		details.put("deviceId", deviceId.toString());
		details.put("capabilityKey", operation.capabilityKey());
		details.put("capabilityVersion", operation.capabilityVersion());
		details.put("approvalMode", operation.approvalMode());
		details.put("requesterType", operation.requesterType());
		if (error != null) {
			details.put("error", error);
		}
		audit.log(operation.requesterType(), operation.requesterId(),
			success ? "capability_operation.succeeded" : "capability_operation.failed",
			"capability_operation", operationId.toString(), details, null);
		eventPublisher.publishEvent(new CapabilityOperationResultEvent(operationId,
			operation.resourceId(), success, error));
		broadcastOperation(getOperation(operationId));
	}

	private void sendOperation(UUID operationId) {
		OperationView operation = getOperation(operationId);
		if (!"queued".equals(operation.status()) || !registry.isOnline(operation.deviceId())) {
			return;
		}
		CapabilityService.CapabilityPackageView packageView;
		try {
			packageView = capabilityService.getSignedPackage(operation.capabilityKey(),
				operation.capabilityVersion());
		}
		catch (ApiException ex) {
			log.warn("Capability operation {} cannot be dispatched: {}", operationId, ex.getMessage());
			return;
		}
		CapabilityPermitService.SignedPermit permit = permitService.latest(operationId);
		if (permit == null || !permit.expiresAt().isAfter(Instant.now().plusSeconds(5))) {
			permit = permitService.issue(operationId, operation.deviceId(), operation.capabilityKey(),
				operation.capabilityVersion(), operation.params());
		}
		Map<String, Object> command = new LinkedHashMap<>();
		command.put("type", "capability_command");
		command.put("protocol_version", properties.getProtocolVersion());
		command.put("operation_id", operationId.toString());
		command.put("requester_type", operation.requesterType());
		command.put("requester_id", operation.requesterId());
		command.put("capability_key", operation.capabilityKey());
		command.put("capability_version", operation.capabilityVersion());
		command.put("params", CanonicalJson.canonicalize(gson, operation.params()));
		command.put("package", packageView);
		Map<String, Object> permitView = new LinkedHashMap<>();
		permitView.put("payload", permit.payload());
		permitView.put("signature", permit.signature());
		permitView.put("keyId", permit.signingKeyId());
		command.put("permit", permitView);
		registry.send(operation.deviceId(), gson.toJson(command));
	}

	@Transactional
	public OperationView approve(UUID id, ApprovalRequest request, AuthPrincipal principal) {
		requireKind(principal, AuthPrincipal.Kind.HUMAN);
		OperationView operation = getOperation(id);
		if (!"pending".equals(operation.status())) {
			throw ApiException.conflict("operation_not_pending", "操作单不在待审批状态");
		}
		if (operation.expiresAt() != null && !operation.expiresAt().isAfter(Instant.now())) {
			throw ApiException.conflict("operation_expired", "操作单审批窗口已过期");
		}
		CapabilityService.EffectiveCapabilityView capability = capabilityService.authorize(
			operation.deviceId(), operation.capabilityKey(), operation.capabilityVersion(), operation.params());
		String mode = request == null || request.mode() == null ? "" : request.mode().trim();
		if (!List.of("single", "time_window", "permanent").contains(mode)) {
			throw ApiException.badRequest("invalid_approval_mode",
				"审批模式只能是 single、time_window 或 permanent");
		}
		if (sandboxDegraded(operation.deviceId(), capability) && !"single".equals(mode)) {
			throw ApiException.forbidden("sandbox_degraded_requires_single_approval",
				"当前设备不支持只读沙箱，这类操作必须逐次人工批准");
		}
		Instant now = Instant.now();
		Instant expiresAt = null;
		UUID consentId = null;
		String note = request == null ? null : request.note();
		if ("time_window".equals(mode)) {
			if (request.ttlSeconds() == null || request.ttlSeconds() <= 0
					|| request.ttlSeconds() > MAX_TIME_CONSENT_SECONDS) {
				throw ApiException.badRequest("invalid_consent_ttl", "限时同意需要 1 秒到 30 天之间的时长");
			}
			expiresAt = now.plusSeconds(request.ttlSeconds());
		}
		if ("permanent".equals(mode) && capability.mutatesState()) {
			throw ApiException.forbidden("permanent_consent_not_allowed", "写操作不能使用永久同意");
		}
		if (!"single".equals(mode) && !sandboxDegraded(operation.deviceId(), capability)) {
			consentId = createConsent(operation, mode, expiresAt, principal, note).id();
		}
		jdbc.update("""
			UPDATE capability_operations
			SET status = 'queued', approval_mode = ?, consent_id = ?, decided_by = ?,
				decided_at = ?, decision_note = ?, updated_at = ?
			WHERE id = ? AND status = 'pending'
			""", mode, consentId == null ? null : consentId.toString(), principal.id().toString(),
			Timestamp.from(now), note, Timestamp.from(now), id.toString());
		permitService.issue(id, operation.deviceId(), operation.capabilityKey(),
			operation.capabilityVersion(), operation.params());
		List<String> warnings = operationWarnings(operation.deviceId(), capability, operation.params());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("mode", mode);
		details.put("consentId", consentId == null ? null : consentId.toString());
		if (!warnings.isEmpty()) {
			details.put("warnings", warnings);
		}
		audit(principal, "capability_operation.approved", "capability_operation", id.toString(), details);
		OperationView view = getOperation(id);
		broadcastOperation(view);
		return view;
	}

	@Transactional
	public OperationView reject(UUID id, RejectRequest request, AuthPrincipal principal) {
		requireKind(principal, AuthPrincipal.Kind.HUMAN);
		OperationView operation = getOperation(id);
		if (!"pending".equals(operation.status())) {
			throw ApiException.conflict("operation_not_pending", "操作单不在待审批状态");
		}
		Instant now = Instant.now();
		jdbc.update("""
			UPDATE capability_operations
			SET status = 'rejected', decided_by = ?, decided_at = ?, decision_note = ?, updated_at = ?
			WHERE id = ? AND status = 'pending'
			""", principal.id().toString(), Timestamp.from(now),
			request == null ? null : request.note(), Timestamp.from(now), id.toString());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("note", request == null ? null : request.note());
		audit(principal, "capability_operation.rejected", "capability_operation", id.toString(), details);
		OperationView view = getOperation(id);
		broadcastOperation(view);
		return view;
	}

	@Transactional(readOnly = true)
	public List<ConsentView> listConsents() {
		return jdbc.query("SELECT " + CONSENT_COLUMNS
			+ " FROM capability_consents ORDER BY created_at DESC", (rs, rowNum) -> consentView(rs));
	}

	@Transactional
	public ConsentView revokeConsent(UUID id, AuthPrincipal principal) {
		requireKind(principal, AuthPrincipal.Kind.HUMAN);
		Instant now = Instant.now();
		int updated = jdbc.update("""
			UPDATE capability_consents SET status = 'revoked', revoked_by = ?, revoked_at = ?, updated_at = ?
			WHERE id = ? AND status = 'active'
			""", principal.id().toString(), Timestamp.from(now), Timestamp.from(now), id.toString());
		if (updated == 0) {
			List<ConsentView> rows = jdbc.query("SELECT " + CONSENT_COLUMNS
				+ " FROM capability_consents WHERE id = ?", (rs, rowNum) -> consentView(rs), id.toString());
			if (rows.isEmpty()) {
				throw ApiException.notFound("consent_not_found", "审批同意不存在");
			}
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("consentId", id.toString());
		audit(principal, "capability_consent.revoked", "capability_consent", id.toString(), details);
		ConsentView view = jdbc.queryForObject("SELECT " + CONSENT_COLUMNS
			+ " FROM capability_consents WHERE id = ?", (rs, rowNum) -> consentView(rs), id.toString());
		realtimePublisher.broadcastConsent(view, pendingCount());
		return view;
	}

	private ConsentView createConsent(OperationView operation, String mode, Instant expiresAt,
			AuthPrincipal principal, String note) {
		UUID id = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO capability_consents(id, subject_type, subject_id, device_id, capability_key,
				capability_version, params, params_hash, mode, expires_at, status, created_by, created_at,
				updated_at, note)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'active', ?, ?, ?, ?)
			""", id.toString(), operation.requesterType(), operation.requesterId(),
			operation.deviceId().toString(), operation.capabilityKey(), operation.capabilityVersion(),
			json(operation.params()), paramsHash(operation.params()), mode,
			expiresAt == null ? null : Timestamp.from(expiresAt), principal.id().toString(),
			Timestamp.from(now), Timestamp.from(now), note);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("scope", "subject+device+capability+version+params");
		details.put("mode", mode);
		details.put("expiresAt", expiresAt == null ? null : expiresAt.toString());
		audit(principal, "capability_consent.created", "capability_consent", id.toString(), details);
		ConsentView view = getConsent(id);
		realtimePublisher.broadcastConsent(view, pendingCount());
		return view;
	}

	private void broadcastOperation(OperationView view) {
		realtimePublisher.broadcastOperation(view, pendingCount());
	}

	private ConsentView getConsent(UUID id) {
		List<ConsentView> rows = jdbc.query("SELECT " + CONSENT_COLUMNS
			+ " FROM capability_consents WHERE id = ?", (rs, rowNum) -> consentView(rs), id.toString());
		if (rows.isEmpty()) {
			throw ApiException.notFound("consent_not_found", "审批同意不存在");
		}
		return rows.getFirst();
	}

	private ConsentView findMatchingConsent(String subjectType, String subjectId, UUID deviceId,
			String capabilityKey, String capabilityVersion, String paramsHash, Instant now) {
		List<ConsentView> rows = jdbc.query("SELECT " + CONSENT_COLUMNS + """
			FROM capability_consents
			WHERE subject_type = ? AND subject_id = ? AND device_id = ? AND capability_key = ?
			  AND capability_version = ? AND params_hash = ? AND status = 'active'
			  AND (expires_at IS NULL OR expires_at > ?)
			ORDER BY CASE mode WHEN 'permanent' THEN 0 ELSE 1 END, created_at
			LIMIT 1
			""", (rs, rowNum) -> consentView(rs), subjectType, subjectId, deviceId.toString(),
			capabilityKey, capabilityVersion, paramsHash, Timestamp.from(now));
		return rows.isEmpty() ? null : rows.getFirst();
	}

	private void insertOperation(UUID id, String requesterType, String requesterId, OperationInput input,
			String approvalMode, String status, UUID consentId, UUID decidedBy, Instant decidedAt,
			String decisionNote, UUID resourceId) {
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO capability_operations(id, requester_type, requester_id, device_id,
				capability_key, capability_version, params, params_hash, purpose, status,
				approval_mode, consent_id, resource_id, decided_by, decided_at, decision_note,
				expires_at, created_at, updated_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", id.toString(), requesterType, requesterId, input.deviceId().toString(),
			input.capabilityKey(), input.capabilityVersion(), json(input.params()), input.paramsHash(),
			input.purpose(), status, approvalMode, consentId == null ? null : consentId.toString(),
			resourceId == null ? null : resourceId.toString(),
			decidedBy == null ? null : decidedBy.toString(),
			decidedAt == null ? null : Timestamp.from(decidedAt), decisionNote,
			"pending".equals(status)
				? Timestamp.from(now.plusSeconds(properties.getApprovalWindowSeconds())) : null,
			Timestamp.from(now), Timestamp.from(now));
		if ("queued".equals(status)) {
			permitService.issue(id, input.deviceId(), input.capabilityKey(), input.capabilityVersion(),
				input.params());
		}
	}

	private OperationInput validateInput(OperationCreateRequest request) {
		if (request == null || request.deviceId() == null) {
			throw ApiException.badRequest("invalid_operation", "设备和能力不能为空");
		}
		if (request.capabilityKey() == null || request.capabilityKey().isBlank()) {
			throw ApiException.badRequest("invalid_capability_key", "能力 key 不能为空");
		}
		if (request.capabilityVersion() == null || request.capabilityVersion().isBlank()) {
			throw ApiException.badRequest("invalid_capability_version", "能力版本不能为空");
		}
		Map<String, Object> params = request.params() == null ? Map.of() : request.params();
		String purpose = request.purpose() == null ? null : request.purpose().trim();
		if (purpose != null && purpose.length() > 255) {
			throw ApiException.badRequest("invalid_purpose", "purpose 过长");
		}
		return new OperationInput(request.deviceId(), request.capabilityKey(), request.capabilityVersion(),
			params, paramsHash(params), purpose);
	}

	private Map<String, Object> operationDetails(OperationInput input, String status, String approvalMode) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("deviceId", input.deviceId().toString());
		details.put("capabilityKey", input.capabilityKey());
		details.put("capabilityVersion", input.capabilityVersion());
		details.put("status", status);
		details.put("approvalMode", approvalMode);
		details.put("paramsHash", input.paramsHash());
		return details;
	}

	private void requireKind(AuthPrincipal principal, AuthPrincipal.Kind kind) {
		if (principal == null || principal.kind() != kind) {
			throw ApiException.unauthorized("unauthorized", "当前身份无权访问");
		}
	}

	private OperationView operationView(java.sql.ResultSet rs) throws java.sql.SQLException {
		UUID consentId = rs.getString("consent_id") == null ? null : UUID.fromString(rs.getString("consent_id"));
		UUID resourceId = rs.getString("resource_id") == null ? null : UUID.fromString(rs.getString("resource_id"));
		UUID decidedBy = rs.getString("decided_by") == null ? null : UUID.fromString(rs.getString("decided_by"));
		UUID deviceId = UUID.fromString(rs.getString("device_id"));
		Map<String, Object> params = map(rs.getString("params"));
		return new OperationView(UUID.fromString(rs.getString("id")), rs.getString("requester_type"),
			rs.getString("requester_id"), deviceId,
			rs.getString("capability_key"), rs.getString("capability_version"),
			params, rs.getString("purpose"), rs.getString("status"),
			rs.getString("approval_mode"), consentId, resourceId, instant(rs, "expires_at"),
			decidedBy, instant(rs, "decided_at"),
			rs.getString("decision_note"), map(rs.getString("result")), rs.getString("error_text"),
			instant(rs, "finished_at"), instant(rs, "created_at"), instant(rs, "updated_at"),
			operationWarnings(deviceId, rs.getString("capability_key"), rs.getString("capability_version"),
				params));
	}

	private List<String> operationWarnings(UUID deviceId, String capabilityKey, String capabilityVersion,
			Map<String, Object> params) {
		List<String> warnings = new ArrayList<>(sshUserWarnings(deviceId, capabilityKey, params));
		try {
			CapabilityService.CapabilityVersionView version = capabilityService.getVersion(
				capabilityKey, capabilityVersion);
			if (!version.mutatesState() && version.sandbox() && !sandboxSupported(deviceId)) {
				warnings.add("当前设备不支持只读沙箱；本能力会降级为无沙箱执行，必须逐次人工批准。");
			}
		}
		catch (ApiException ignored) {
			// The operation may reference a capability version that is no longer available.
		}
		return warnings;
	}

	private List<String> operationWarnings(UUID deviceId,
			CapabilityService.EffectiveCapabilityView capability, Map<String, Object> params) {
		List<String> warnings = new ArrayList<>(sshUserWarnings(deviceId, capability.capabilityKey(), params));
		if (sandboxDegraded(deviceId, capability)) {
			warnings.add("当前设备不支持只读沙箱；本能力会降级为无沙箱执行，必须逐次人工批准。");
		}
		return warnings;
	}

	private boolean sandboxDegraded(UUID deviceId,
			CapabilityService.EffectiveCapabilityView capability) {
		return !capability.mutatesState() && capability.sandbox() && !sandboxSupported(deviceId);
	}

	private boolean sandboxSupported(UUID deviceId) {
		List<Boolean> values = jdbc.query("SELECT sandbox_supported FROM devices WHERE id = ?",
			(rs, rowNum) -> rs.getObject("sandbox_supported") == null ? null
				: rs.getBoolean("sandbox_supported"), deviceId.toString());
		// Devices that have not reported a probe result are treated as the old
		// behavior (supported) so an in-place server upgrade does not force
		// every legacy device into manual approval. An explicit false still
		// triggers the degradation path.
		return values.isEmpty() || values.getFirst() == null || values.getFirst();
	}

	private List<String> sshUserWarnings(UUID deviceId, String capabilityKey, Map<String, Object> params) {
		if (!"authorized_keys.set".equals(capabilityKey) || params == null) {
			return List.of();
		}
		Object raw = params.get("ssh_user");
		if (!(raw instanceof String sshUser) || sshUser.isBlank()) {
			return List.of();
		}
		if (!resultConfigService.isSshUserBlocked(deviceId, sshUser)) {
			return List.of();
		}
		return List.of("SSH 用户 " + sshUser
			+ " 已被服务端禁止；批准后仍会下发，设备 helper 还会校验本地白名单。");
	}

	private ConsentView consentView(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new ConsentView(UUID.fromString(rs.getString("id")), rs.getString("subject_type"),
			rs.getString("subject_id"), UUID.fromString(rs.getString("device_id")),
			rs.getString("capability_key"), rs.getString("capability_version"),
			map(rs.getString("params")), rs.getString("mode"), instant(rs, "expires_at"),
			rs.getString("status"),
			rs.getString("created_by") == null ? null : UUID.fromString(rs.getString("created_by")),
			instant(rs, "created_at"),
			rs.getString("revoked_by") == null ? null : UUID.fromString(rs.getString("revoked_by")),
			instant(rs, "revoked_at"), rs.getString("note"));
	}

	private OperationView dshView(OperationView view) {
		if (view.result() == null || view.result().isEmpty()) {
			return view;
		}
		Map<String, Object> filtered = resultConfigService.apply(view.deviceId(),
			view.capabilityKey(), view.capabilityVersion(), view.result());
		if (filtered == view.result()) {
			return view;
		}
		return new OperationView(view.id(), view.requesterType(), view.requesterId(), view.deviceId(),
			view.capabilityKey(), view.capabilityVersion(), view.params(), view.purpose(),
			view.status(), view.approvalMode(), view.consentId(), view.resourceId(), view.expiresAt(),
			view.decidedBy(), view.decidedAt(), view.decisionNote(), filtered, view.error(),
			view.finishedAt(), view.createdAt(), view.updatedAt(), view.warnings());
	}

	private Map<String, Object> map(String json) {
		if (json == null || json.isBlank()) {
			return Map.of();
		}
		return gson.fromJson(json, new TypeToken<Map<String, Object>>() { }.getType());
	}

	private String json(Map<String, Object> params) {
		return gson.toJson(params == null ? Map.of() : params);
	}

	private String paramsHash(Map<String, Object> params) {
		JsonElement normalized = canonicalize(gson.toJsonTree(params == null ? Map.of() : params));
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
				.digest(gson.toJson(normalized).getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private JsonElement canonicalize(JsonElement element) {
		if (element.isJsonObject()) {
			JsonObject sorted = new JsonObject();
			TreeMap<String, JsonElement> keys = new TreeMap<>();
			element.getAsJsonObject().entrySet().forEach(entry -> keys.put(entry.getKey(), entry.getValue()));
			keys.forEach((key, value) -> sorted.add(key, canonicalize(value)));
			return sorted;
		}
		if (element.isJsonArray()) {
			JsonArray array = new JsonArray();
			element.getAsJsonArray().forEach(item -> array.add(canonicalize(item)));
			return array;
		}
		return element;
	}

	private Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private void audit(AuthPrincipal principal, String action, String targetType, String targetId,
			Map<String, Object> details) {
		String actorType = principal == null ? null
			: principal.kind() == AuthPrincipal.Kind.DSH ? "dsh" : "user";
		audit.log(actorType, principal == null ? null : principal.id().toString(), action, targetType,
			targetId, details, null);
	}

	private record OperationInput(UUID deviceId, String capabilityKey, String capabilityVersion,
		Map<String, Object> params, String paramsHash, String purpose) {
	}
}
