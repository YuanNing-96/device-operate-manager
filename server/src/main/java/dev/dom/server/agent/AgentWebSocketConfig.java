package dev.dom.server.agent;

import dev.dom.server.config.DomProperties;
import dev.dom.server.device.DeviceService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@Configuration
@EnableWebSocket
public class AgentWebSocketConfig implements WebSocketConfigurer {

	private final AgentWebSocketHandler handler;
	private final DeviceService deviceService;
	private final DomProperties properties;

	public AgentWebSocketConfig(AgentWebSocketHandler handler, DeviceService deviceService,
			DomProperties properties) {
		this.handler = handler;
		this.deviceService = deviceService;
		this.properties = properties;
	}

	@Override
	public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
		registry.addHandler(handler, "/ws/agent")
			.addInterceptors(new AgentHandshakeInterceptor(deviceService, properties))
			.setAllowedOriginPatterns("*");
	}

	@Bean
	public ServletServerContainerFactoryBean webSocketContainer() {
		ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
		container.setMaxTextMessageBufferSize(2 * 1024 * 1024);
		container.setMaxBinaryMessageBufferSize(2 * 1024 * 1024);
		return container;
	}
}
