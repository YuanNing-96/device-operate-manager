package dev.dom.server.realtime;

import java.util.Map;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

public class RealtimeHandshakeInterceptor implements HandshakeInterceptor {

	private final RealtimeTicketService ticketService;

	public RealtimeHandshakeInterceptor(RealtimeTicketService ticketService) {
		this.ticketService = ticketService;
	}

	@Override
	public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
			WebSocketHandler wsHandler, Map<String, Object> attributes) {
		String ticket = UriComponentsBuilder.fromUri(request.getURI()).build()
			.getQueryParams().getFirst("ticket");
		Optional<RealtimeTicketService.TicketSubject> subject = ticketService.consume(ticket);
		if (subject.isEmpty()) {
			response.setStatusCode(HttpStatus.UNAUTHORIZED);
			return false;
		}
		attributes.put("userId", subject.get().userId());
		attributes.put("sessionId", subject.get().sessionId());
		attributes.put("username", subject.get().username());
		return true;
	}

	@Override
	public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
			WebSocketHandler wsHandler, Exception exception) {
	}
}
