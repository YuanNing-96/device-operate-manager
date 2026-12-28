package dev.dom.server.realtime;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.auth.AuthService;
import dev.dom.server.auth.Tokens;
import dev.dom.server.common.ApiException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Issues short-lived, one-time tickets for the browser/Android event WebSocket.
 * The long-lived human session token never appears in a WebSocket URL.
 */
@Service
public class RealtimeTicketService {

	private static final Duration TICKET_TTL = Duration.ofSeconds(60);

	private final AuthService authService;
	private final ConcurrentHashMap<String, TicketSubject> tickets = new ConcurrentHashMap<>();

	public RealtimeTicketService(AuthService authService) {
		this.authService = authService;
	}

	public IssuedTicket issue(AuthPrincipal principal) {
		if (principal == null || principal.kind() != AuthPrincipal.Kind.HUMAN
				|| principal.sessionId() == null || !authService.isHumanSessionActive(principal.sessionId())) {
			throw ApiException.unauthorized("unauthorized", "需要登录");
		}
		String raw = Tokens.random("dom_ws_");
		Instant expiresAt = Instant.now().plus(TICKET_TTL);
		tickets.put(raw, new TicketSubject(principal.id(), principal.sessionId(),
			principal.name(), expiresAt));
		return new IssuedTicket(raw, expiresAt, "/ws/events");
	}

	public Optional<TicketSubject> consume(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		TicketSubject ticket = tickets.remove(raw);
		if (ticket == null || !ticket.expiresAt().isAfter(Instant.now())) {
			return Optional.empty();
		}
		if (!authService.isHumanSessionActive(ticket.sessionId())) {
			return Optional.empty();
		}
		return Optional.of(ticket);
	}

	@Scheduled(fixedDelay = 30_000)
	public void removeExpired() {
		Instant now = Instant.now();
		tickets.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
	}

	public record IssuedTicket(String ticket, Instant expiresAt, String path) {
	}

	public record TicketSubject(UUID userId, UUID sessionId, String username, Instant expiresAt) {
	}
}
