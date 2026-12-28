package dev.dom.server.realtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.auth.AuthService;
import org.junit.jupiter.api.Test;

class RealtimeTicketServiceTests {

	@Test
	void ticketIsOneTimeAndBoundToTheHumanSession() {
		AuthService auth = mock(AuthService.class);
		UUID userId = UUID.randomUUID();
		UUID sessionId = UUID.randomUUID();
		when(auth.isHumanSessionActive(sessionId)).thenReturn(true);
		RealtimeTicketService service = new RealtimeTicketService(auth);
		AuthPrincipal principal = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, userId, sessionId, "admin");

		RealtimeTicketService.IssuedTicket issued = service.issue(principal);

		assertEquals("/ws/events", issued.path());
		assertTrue(issued.expiresAt().isAfter(Instant.now()));
		Optional<RealtimeTicketService.TicketSubject> first = service.consume(issued.ticket());
		assertTrue(first.isPresent());
		assertEquals(sessionId, first.get().sessionId());
		assertEquals(userId, first.get().userId());
		assertTrue(service.consume(issued.ticket()).isEmpty());
	}

	@Test
	void ticketIsRejectedAfterTheHumanSessionIsRevoked() {
		AuthService auth = mock(AuthService.class);
		UUID userId = UUID.randomUUID();
		UUID sessionId = UUID.randomUUID();
		when(auth.isHumanSessionActive(sessionId)).thenReturn(true);
		RealtimeTicketService service = new RealtimeTicketService(auth);
		RealtimeTicketService.IssuedTicket issued = service.issue(
			new AuthPrincipal(AuthPrincipal.Kind.HUMAN, userId, sessionId, "admin"));
		when(auth.isHumanSessionActive(sessionId)).thenReturn(false);

		assertTrue(service.consume(issued.ticket()).isEmpty());
		assertFalse(service.consume("not-a-ticket").isPresent());
	}
}
