package dev.dom.server.realtime;

import java.util.LinkedHashMap;
import java.util.Map;

import dev.dom.server.auth.AuthGuards;
import dev.dom.server.auth.AuthPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/realtime")
public class RealtimeController {

	private final RealtimeTicketService ticketService;

	public RealtimeController(RealtimeTicketService ticketService) {
		this.ticketService = ticketService;
	}

	@PostMapping("/ticket")
	public Map<String, Object> ticket(Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		RealtimeTicketService.IssuedTicket issued = ticketService.issue(principal);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("ticket", issued.ticket());
		result.put("expiresAt", issued.expiresAt().toString());
		result.put("path", issued.path());
		return result;
	}
}
