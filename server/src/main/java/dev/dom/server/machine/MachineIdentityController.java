package dev.dom.server.machine;

import java.util.List;
import java.util.UUID;

import dev.dom.server.auth.AuthGuards;
import dev.dom.server.auth.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/machine-identities")
public class MachineIdentityController {

	private final MachineIdentityService service;

	public MachineIdentityController(MachineIdentityService service) {
		this.service = service;
	}

	@PostMapping
	public MachineIdentityService.CreatedIdentity create(@RequestBody CreateRequest request,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return service.create(principal.id(), request.name());
	}

	@GetMapping
	public List<MachineIdentityService.MachineIdentityView> list() {
		return service.list();
	}

	@PostMapping("/{id}/revoke")
	public void revoke(@PathVariable UUID id, Authentication authentication, HttpServletRequest http) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		service.revoke(id, principal.id(), http.getRemoteAddr());
	}

	public record CreateRequest(String name) {
	}
}
