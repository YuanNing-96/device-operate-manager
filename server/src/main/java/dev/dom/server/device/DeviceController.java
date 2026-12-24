package dev.dom.server.device;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.dom.server.auth.AuthGuards;
import dev.dom.server.auth.AuthPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {

	private final DeviceService deviceService;

	public DeviceController(DeviceService deviceService) {
		this.deviceService = deviceService;
	}

	@GetMapping
	public List<DeviceService.DeviceView> list() {
		return deviceService.listDevices();
	}

	@PatchMapping("/{id}")
	public DeviceService.DeviceView update(@PathVariable UUID id,
			@RequestBody DeviceService.DeviceUpdate update, Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		deviceService.updateDevice(id, update, principal.id(), principal.name());
		return deviceService.getDevice(id);
	}

	@GetMapping("/{id}/metrics")
	public Map<String, Object> metrics(@PathVariable UUID id,
			@RequestParam(defaultValue = "50") int limit) {
		return Map.of("deviceId", id, "metrics", deviceService.metricsHistory(id, limit));
	}

	@PutMapping("/{id}/ssh-blocked-users")
	public DeviceService.DeviceView setSshBlockedUsers(@PathVariable UUID id,
			@RequestBody SshBlockedUsersRequest request, Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return deviceService.updateSshBlockedUsers(id, request == null ? null : request.users(),
			principal.id());
	}

	public record SshBlockedUsersRequest(List<String> users) {
	}
}
