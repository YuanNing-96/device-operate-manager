package dev.dom.server.capability;

import java.util.List;
import java.util.UUID;

import dev.dom.server.auth.AuthGuards;
import dev.dom.server.auth.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/machine/resources")
public class MachineCapabilityResourceController {

	private final CapabilityResourceService resourceService;

	public MachineCapabilityResourceController(CapabilityResourceService resourceService) {
		this.resourceService = resourceService;
	}

	@GetMapping
	public List<CapabilityResourceService.ResourceView> list(Authentication authentication) {
		AuthPrincipal principal = AuthGuards.machine(authentication);
		return resourceService.listForMachine(principal.id());
	}

	@GetMapping("/{id}")
	public CapabilityResourceService.ResourceView get(@PathVariable UUID id,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.machine(authentication);
		return resourceService.getForMachine(id, principal.id());
	}

	@PostMapping("/{id}/revoke")
	public CapabilityResourceService.ResourceView revoke(@PathVariable UUID id,
			Authentication authentication, HttpServletRequest http) {
		AuthPrincipal principal = AuthGuards.machine(authentication);
		return resourceService.revoke(id, principal, http.getRemoteAddr());
	}
}
