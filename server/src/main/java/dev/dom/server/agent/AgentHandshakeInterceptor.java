package dev.dom.server.agent;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import dev.dom.server.config.DomProperties;
import dev.dom.server.device.DeviceService;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

public class AgentHandshakeInterceptor implements HandshakeInterceptor {

	private final DeviceService deviceService;
	private final DomProperties properties;

	public AgentHandshakeInterceptor(DeviceService deviceService, DomProperties properties) {
		this.deviceService = deviceService;
		this.properties = properties;
	}

	@Override
	public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
			WebSocketHandler wsHandler, Map<String, Object> attributes) {
		String authorization = request.getHeaders().getFirst("Authorization");
		if (authorization == null || !authorization.startsWith("Bearer ")) {
			response.setStatusCode(HttpStatus.UNAUTHORIZED);
			return false;
		}
		String protocolVersion = request.getHeaders().getFirst("X-Protocol-Version");
		if (protocolVersion == null || !protocolVersion.equals(String.valueOf(properties.getProtocolVersion()))) {
			response.setStatusCode(HttpStatus.BAD_REQUEST);
			return false;
		}
		Optional<DeviceService.AuthenticatedDevice> device = deviceService
			.authenticateDeviceToken(authorization.substring("Bearer ".length()).trim());
		if (device.isEmpty()) {
			response.setStatusCode(HttpStatus.UNAUTHORIZED);
			return false;
		}
		String remoteIp = null;
		if (request instanceof ServletServerHttpRequest servletRequest) {
			remoteIp = servletRequest.getServletRequest().getRemoteAddr();
		}
		else if (request.getRemoteAddress() != null) {
			remoteIp = request.getRemoteAddress().getHostString();
		}
		attributes.put("deviceId", device.get().id());
		attributes.put("remoteIp", remoteIp);
		attributes.put("protocolVersion", properties.getProtocolVersion());
		return true;
	}

	@Override
	public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
			WebSocketHandler wsHandler, Exception exception) {
	}
}
