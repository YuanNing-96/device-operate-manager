package dev.dom.server.agent;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dom.server.capability.CapabilityOperationService;
import dev.dom.server.capability.CapabilityService;
import dev.dom.server.config.DomProperties;
import dev.dom.server.device.DeviceService;
import dev.dom.server.signing.SigningService;
import dev.dom.server.update.AgentUpdateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class AgentWebSocketHandler extends TextWebSocketHandler {

	private static final Logger log = LoggerFactory.getLogger(AgentWebSocketHandler.class);

	private final AgentConnectionRegistry registry;
	private final DeviceService deviceService;
	private final Gson gson;
	private final DomProperties properties;
	private final CapabilityOperationService capabilityOperationService;
	private final SigningService signingService;
	private final CapabilityService capabilityService;
	private final AgentUpdateService agentUpdateService;

	public AgentWebSocketHandler(AgentConnectionRegistry registry, DeviceService deviceService,
			Gson gson, DomProperties properties,
			CapabilityOperationService capabilityOperationService, SigningService signingService,
			CapabilityService capabilityService, AgentUpdateService agentUpdateService) {
		this.registry = registry;
		this.deviceService = deviceService;
		this.gson = gson;
		this.properties = properties;
		this.capabilityOperationService = capabilityOperationService;
		this.signingService = signingService;
		this.capabilityService = capabilityService;
		this.agentUpdateService = agentUpdateService;
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) {
		UUID deviceId = deviceId(session);
		if (deviceId == null) {
			closeQuietly(session, CloseStatus.POLICY_VIOLATION);
			return;
		}
		WebSocketSession previous = registry.add(deviceId, session);
		if (previous != null && previous.isOpen() && previous != session) {
			closeQuietly(previous, CloseStatus.NORMAL);
		}
		deviceService.markOnline(deviceId, remoteIp(session));
		JsonObject welcome = new JsonObject();
		welcome.addProperty("type", "hello_ack");
		welcome.addProperty("protocol_version", properties.getProtocolVersion());
		welcome.addProperty("server_time", Instant.now().toString());
		welcome.addProperty("device_id", deviceId.toString());
		welcome.addProperty("signing_key_id", signingService.keyId());
		welcome.addProperty("signing_public_key", signingService.publicKeyBase64());
		welcome.add("deleted_capability_keys", gson.toJsonTree(capabilityService.deletedCapabilityKeys()));
		registry.send(deviceId, gson.toJson(welcome));
		capabilityOperationService.sendQueued(deviceId);
		log.info("Agent connected: {}", deviceId);
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		UUID deviceId = deviceId(session);
		if (deviceId == null) {
			return;
		}
		try {
			JsonObject payload = JsonParser.parseString(message.getPayload()).getAsJsonObject();
			String type = payload.has("type") ? payload.get("type").getAsString() : "";
			switch (type) {
				case "heartbeat" -> {
					String agentVersion = null;
					if (payload.has("agent_version") && payload.get("agent_version").isJsonPrimitive()
							&& payload.get("agent_version").getAsJsonPrimitive().isString()) {
						agentVersion = payload.get("agent_version").getAsString();
					}
					JsonObject metrics = payload.has("metrics") && payload.get("metrics").isJsonObject()
						? payload.getAsJsonObject("metrics") : null;
					JsonObject sandbox = payload.has("sandbox") && payload.get("sandbox").isJsonObject()
						? payload.getAsJsonObject("sandbox") : null;
					deviceService.recordHeartbeat(deviceId, metrics, agentVersion,
						remoteIp(session), sandbox);
					agentUpdateService.notifyIfNeeded(deviceId);
				}
				case "inventory" -> deviceService.recordInventory(deviceId, payload);
				case "capability_result" -> capabilityOperationService.handleResult(deviceId, payload);
				case "agent_update_result" -> agentUpdateService.handleResult(deviceId, payload);
				default -> log.debug("Ignoring unknown agent message type '{}' from {}", type, deviceId);
			}
		}
		catch (Exception ex) {
			log.warn("Bad agent message from {}: {}", deviceId, ex.getMessage());
		}
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		UUID deviceId = deviceId(session);
		if (deviceId != null && registry.remove(deviceId, session)) {
			log.info("Agent disconnected: {}", deviceId);
		}
	}

	@Override
	public void handleTransportError(WebSocketSession session, Throwable exception) {
		closeQuietly(session, CloseStatus.SERVER_ERROR);
	}

	private UUID deviceId(WebSocketSession session) {
		Object value = session.getAttributes().get("deviceId");
		return value instanceof UUID uuid ? uuid : null;
	}

	private String remoteIp(WebSocketSession session) {
		Object value = session.getAttributes().get("remoteIp");
		return value instanceof String ip ? ip : null;
	}

	private void closeQuietly(WebSocketSession session, CloseStatus status) {
		try {
			if (session.isOpen()) {
				session.close(status);
			}
		}
		catch (Exception ignored) {
		}
	}
}
