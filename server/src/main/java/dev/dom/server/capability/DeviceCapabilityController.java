package dev.dom.server.capability;

import java.util.List;
import java.util.UUID;

import dev.dom.server.auth.AuthGuards;
import dev.dom.server.auth.AuthPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/devices/{deviceId}")
public class DeviceCapabilityController {

	private final CapabilityService capabilityService;

	public DeviceCapabilityController(CapabilityService capabilityService) {
		this.capabilityService = capabilityService;
	}

	@GetMapping("/capability-policies")
	public List<CapabilityService.PolicyView> listDevicePolicies(@PathVariable UUID deviceId) {
		return capabilityService.listDevicePolicies(deviceId);
	}

	@PutMapping("/capability-policies/{capabilityKey}")
	public CapabilityService.PolicyView putDevicePolicy(@PathVariable UUID deviceId,
			@PathVariable String capabilityKey, @RequestBody CapabilityService.CapabilityPolicyRequest request,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return capabilityService.putDevicePolicy(deviceId, capabilityKey, request, principal);
	}

	@DeleteMapping("/capability-policies/{capabilityKey}")
	public void removeDevicePolicy(@PathVariable UUID deviceId, @PathVariable String capabilityKey,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		capabilityService.removeDevicePolicy(deviceId, capabilityKey, principal);
	}

	@GetMapping("/effective-capabilities")
	public List<CapabilityService.EffectiveCapabilityView> effective(@PathVariable UUID deviceId) {
		return capabilityService.effectiveCapabilities(deviceId);
	}
}
