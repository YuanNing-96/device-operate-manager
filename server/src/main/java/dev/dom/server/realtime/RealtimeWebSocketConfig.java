package dev.dom.server.realtime;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class RealtimeWebSocketConfig implements WebSocketConfigurer {

	private final RealtimeWebSocketHandler handler;
	private final RealtimeTicketService ticketService;

	public RealtimeWebSocketConfig(RealtimeWebSocketHandler handler, RealtimeTicketService ticketService) {
		this.handler = handler;
		this.ticketService = ticketService;
	}

	@Override
	public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
		registry.addHandler(handler, "/ws/events")
			.addInterceptors(new RealtimeHandshakeInterceptor(ticketService))
			.setAllowedOriginPatterns("*");
	}
}
