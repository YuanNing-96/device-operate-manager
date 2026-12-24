package dev.dom.server.auth;

import java.util.UUID;

public record AuthPrincipal(Kind kind, UUID id, UUID sessionId, String name) {

	public enum Kind {
		HUMAN, MACHINE, DEVICE
	}

	public String authority() {
		return kind.name();
	}
}
