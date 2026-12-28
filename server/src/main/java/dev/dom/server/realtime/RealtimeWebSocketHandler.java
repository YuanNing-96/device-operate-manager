package dev.dom.server.realtime;

import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dom.server.capability.CapabilityOperationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class RealtimeWebSocketHandler extends TextWebSocketHandler {

	private static final Logger log = LoggerFactory.getLogger(RealtimeWebSocketHandler.class);

	private final RealtimeConnectionRegistry registry;
	private final RealtimeEventPublisher eventPublisher;
	private final CapabilityOperationService operationService;

	public RealtimeWebSocketHandler(RealtimeConnectionRegistry registry,
			RealtimeEventPublisher eventPublisher, CapabilityOperationService operationService) {
		this.registry = registry;
		this.eventPublisher = eventPublisher;
		this.operationService = operationService;
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) {
		if (!session.getAttributes().containsKey("userId")) {
			closeQuietly(session);
			return;
		}
		registry.add(session);
		try {
			eventPublisher.sendSnapshot(session, operationService.listOperations(),
				operationService.listConsents(), operationService.pendingCount());
		}
		catch (Exception ex) {
			log.warn("Cannot send realtime snapshot to {}: {}", session.getId(), ex.getMessage());
			registry.remove(session);
			closeQuietly(session);
		}
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		try {
			JsonObject payload = JsonParser.parseString(message.getPayload()).getAsJsonObject();
			String type = payload.has("type") ? payload.get("type").getAsString() : "";
			if ("refresh".equals(type)) {
				eventPublisher.sendSnapshot(session, operationService.listOperations(),
					operationService.listConsents(), operationService.pendingCount());
			}
			// pong is accepted but needs no server-side processing.
		}
		catch (Exception ex) {
			log.debug("Ignoring invalid realtime message from {}: {}", session.getId(), ex.getMessage());
		}
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		registry.remove(session);
	}

	@Override
	public void handleTransportError(WebSocketSession session, Throwable exception) {
		registry.remove(session);
		closeQuietly(session);
	}

	@Scheduled(fixedDelay = 1000)
	public void heartbeat() {
		if (registry.size() == 0) {
			return;
		}
		try {
			eventPublisher.broadcastPing(operationService.pendingCount());
		}
		catch (Exception ex) {
			log.debug("Realtime heartbeat failed: {}", ex.getMessage());
		}
	}

	private void closeQuietly(WebSocketSession session) {
		try {
			if (session.isOpen()) {
				session.close(CloseStatus.POLICY_VIOLATION);
			}
		}
		catch (Exception ignored) {
		}
	}
}
