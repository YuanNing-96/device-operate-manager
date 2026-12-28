package dev.dom.server.agent;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

@Component
public class AgentConnectionRegistry {

	private final Map<UUID, WebSocketSession> sessions = new ConcurrentHashMap<>();

	public WebSocketSession add(UUID deviceId, WebSocketSession session) {
		return sessions.put(deviceId, session);
	}

	public boolean remove(UUID deviceId, WebSocketSession session) {
		return sessions.remove(deviceId, session);
	}

	public Optional<WebSocketSession> get(UUID deviceId) {
		return Optional.ofNullable(sessions.get(deviceId));
	}

	public boolean isOnline(UUID deviceId) {
		WebSocketSession session = sessions.get(deviceId);
		return session != null && session.isOpen();
	}

	public boolean send(UUID deviceId, String json) {
		WebSocketSession session = sessions.get(deviceId);
		if (session == null) {
			return false;
		}
		return send(session, json);
	}

	public boolean send(WebSocketSession session, String json) {
		if (session == null || !session.isOpen()) {
			return false;
		}
		try {
			synchronized (session) {
				session.sendMessage(new TextMessage(json));
			}
			return true;
		}
		catch (IOException ex) {
			return false;
		}
	}

	public void sendAll(String json) {
		for (UUID deviceId : sessions.keySet()) {
			send(deviceId, json);
		}
	}
}
