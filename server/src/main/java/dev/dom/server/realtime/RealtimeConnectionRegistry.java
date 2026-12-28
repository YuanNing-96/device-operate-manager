package dev.dom.server.realtime;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

@Component
public class RealtimeConnectionRegistry {

	private static final Logger log = LoggerFactory.getLogger(RealtimeConnectionRegistry.class);

	private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

	public void add(WebSocketSession session) {
		sessions.put(session.getId(), session);
	}

	public void remove(WebSocketSession session) {
		sessions.remove(session.getId());
	}

	public int size() {
		return sessions.size();
	}

	public void send(WebSocketSession session, String json) {
		if (session == null || !session.isOpen()) {
			return;
		}
		try {
			synchronized (session) {
				if (session.isOpen()) {
					session.sendMessage(new TextMessage(json));
				}
			}
		}
		catch (IOException | IllegalStateException ex) {
			log.debug("WebSocket {} send failed: {}", session.getId(), ex.getMessage());
			remove(session);
			closeQuietly(session);
		}
	}

	public void broadcast(String json) {
		for (WebSocketSession session : sessions.values()) {
			send(session, json);
		}
	}

	private void closeQuietly(WebSocketSession session) {
		try {
			if (session.isOpen()) {
				session.close(CloseStatus.SESSION_NOT_RELIABLE);
			}
		}
		catch (Exception ignored) {
		}
	}
}
