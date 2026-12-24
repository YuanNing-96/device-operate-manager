package dev.dom.server.capability;

import java.util.List;
import java.util.UUID;

import dev.dom.server.auth.AuthGuards;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/machine/devices/{deviceId}/capabilities")
public class MachineCapabilityController {

	private final CapabilityService capabilityService;

	public MachineCapabilityController(CapabilityService capabilityService) {
		this.capabilityService = capabilityService;
	}

	@GetMapping
	public List<CapabilityService.EffectiveCapabilityView> effective(@PathVariable UUID deviceId,
			Authentication authentication) {
		AuthGuards.machine(authentication);
		return capabilityService.effectiveCapabilities(deviceId);
	}
}
