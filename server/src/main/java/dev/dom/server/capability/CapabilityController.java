package dev.dom.server.capability;

import java.util.List;

import dev.dom.server.auth.AuthGuards;
import dev.dom.server.auth.AuthPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/capabilities")
public class CapabilityController {

	private final CapabilityService capabilityService;

	public CapabilityController(CapabilityService capabilityService) {
		this.capabilityService = capabilityService;
	}

	@GetMapping
	public List<CapabilityService.CapabilityView> list() {
		return capabilityService.listCapabilities();
	}

	@GetMapping("/{key}")
	public CapabilityService.CapabilityView get(@PathVariable String key) {
		return capabilityService.getCapability(key);
	}

	@GetMapping("/{key}/versions/{version}/package")
	public CapabilityService.CapabilityPackageView packageOf(@PathVariable String key,
			@PathVariable String version) {
		return capabilityService.getSignedPackage(key, version);
	}

	@PostMapping
	public CapabilityService.CapabilityView publish(
			@RequestBody CapabilityService.CapabilityVersionRequest request, Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return capabilityService.publishVersion(request, principal);
	}
}
