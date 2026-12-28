package dev.dom.server.realtime;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import dev.dom.server.capability.CapabilityOperationService;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.WebSocketSession;

@Service
public class RealtimeEventPublisher {

	private final RealtimeConnectionRegistry registry;
	private final Gson gson;

	public RealtimeEventPublisher(RealtimeConnectionRegistry registry, Gson gson) {
		this.registry = registry;
		this.gson = gson;
	}

	public void sendSnapshot(WebSocketSession session,
			List<CapabilityOperationService.OperationView> operations,
			List<CapabilityOperationService.ConsentView> consents, long pendingCount) {
		Map<String, Object> message = new LinkedHashMap<>();
		message.put("type", "snapshot");
		message.put("operations", operations.stream().map(this::operation).toList());
		message.put("consents", consents.stream().map(this::consent).toList());
		message.put("pendingCount", pendingCount);
		message.put("serverTime", Instant.now().toString());
		registry.send(session, gson.toJson(message));
	}

	public void broadcastOperation(CapabilityOperationService.OperationView operation, long pendingCount) {
		Map<String, Object> message = new LinkedHashMap<>();
		message.put("type", "operation");
		message.put("operation", operation(operation));
		message.put("pendingCount", pendingCount);
		registry.broadcast(gson.toJson(message));
	}

	public void broadcastConsent(CapabilityOperationService.ConsentView consent, long pendingCount) {
		Map<String, Object> message = new LinkedHashMap<>();
		message.put("type", "consent");
		message.put("consent", consent(consent));
		message.put("pendingCount", pendingCount);
		registry.broadcast(gson.toJson(message));
	}

	public void broadcastPing(long pendingCount) {
		if (registry.size() == 0) {
			return;
		}
		Map<String, Object> message = new LinkedHashMap<>();
		message.put("type", "ping");
		message.put("pendingCount", pendingCount);
		message.put("serverTime", Instant.now().toString());
		registry.broadcast(gson.toJson(message));
	}

	private Map<String, Object> operation(CapabilityOperationService.OperationView view) {
		Map<String, Object> value = new LinkedHashMap<>();
		value.put("id", text(view.id()));
		value.put("requesterType", view.requesterType());
		value.put("requesterId", view.requesterId());
		value.put("deviceId", text(view.deviceId()));
		value.put("capabilityKey", view.capabilityKey());
		value.put("capabilityVersion", view.capabilityVersion());
		value.put("params", view.params());
		value.put("purpose", view.purpose());
		value.put("status", view.status());
		value.put("approvalMode", view.approvalMode());
		value.put("consentId", text(view.consentId()));
		value.put("resourceId", text(view.resourceId()));
		value.put("expiresAt", text(view.expiresAt()));
		value.put("decidedBy", text(view.decidedBy()));
		value.put("decidedAt", text(view.decidedAt()));
		value.put("decisionNote", view.decisionNote());
		value.put("result", view.result());
		value.put("error", view.error());
		value.put("finishedAt", text(view.finishedAt()));
		value.put("createdAt", text(view.createdAt()));
		value.put("updatedAt", text(view.updatedAt()));
		value.put("warnings", view.warnings() == null ? List.of() : view.warnings());
		return value;
	}

	private Map<String, Object> consent(CapabilityOperationService.ConsentView view) {
		Map<String, Object> value = new LinkedHashMap<>();
		value.put("id", text(view.id()));
		value.put("subjectType", view.subjectType());
		value.put("subjectId", view.subjectId());
		value.put("deviceId", text(view.deviceId()));
		value.put("capabilityKey", view.capabilityKey());
		value.put("capabilityVersion", view.capabilityVersion());
		value.put("params", view.params());
		value.put("mode", view.mode());
		value.put("expiresAt", text(view.expiresAt()));
		value.put("status", view.status());
		value.put("createdBy", text(view.createdBy()));
		value.put("createdAt", text(view.createdAt()));
		value.put("revokedBy", text(view.revokedBy()));
		value.put("revokedAt", text(view.revokedAt()));
		value.put("note", view.note());
		return value;
	}

	private String text(UUID value) {
		return value == null ? null : value.toString();
	}

	private String text(Instant value) {
		return value == null ? null : value.truncatedTo(ChronoUnit.MILLIS).toString();
	}
}
