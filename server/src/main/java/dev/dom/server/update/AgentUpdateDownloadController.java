package dev.dom.server.update;

import java.util.Optional;
import java.util.UUID;

import dev.dom.server.common.ApiException;
import dev.dom.server.config.DomProperties;
import dev.dom.server.device.DeviceService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/agent/updates")
public class AgentUpdateDownloadController {

	private final AgentUpdateService service;
	private final DeviceService deviceService;
	private final DomProperties properties;

	public AgentUpdateDownloadController(AgentUpdateService service, DeviceService deviceService,
			DomProperties properties) {
		this.service = service;
		this.deviceService = deviceService;
		this.properties = properties;
	}

	@GetMapping("/{id}/download")
	public ResponseEntity<byte[]> download(@PathVariable UUID id,
			@RequestHeader(value = "Authorization", required = false) String authorization) {
		if (authorization == null || !authorization.startsWith("Bearer ")) {
			throw ApiException.unauthorized("unauthorized", "需要设备令牌");
		}
		Optional<DeviceService.AuthenticatedDevice> device = deviceService.authenticateDeviceToken(
			authorization.substring("Bearer ".length()).trim());
		if (device.isEmpty()) {
			throw ApiException.unauthorized("unauthorized", "设备令牌无效");
		}
		AgentUpdateService.PackageContent content = service.content(id);
		return ResponseEntity.ok()
			.header(HttpHeaders.CONTENT_DISPOSITION,
				ContentDisposition.attachment().filename(content.filename()).build().toString())
			.contentType(MediaType.APPLICATION_OCTET_STREAM)
			.body(content.content());
	}
}
