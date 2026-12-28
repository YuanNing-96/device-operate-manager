package dev.dom.server.capability;

import java.util.List;
import java.util.UUID;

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
@RequestMapping("/api/dsh/operations")
public class DshCapabilityOperationController {

	private final CapabilityOperationService operationService;

	public DshCapabilityOperationController(CapabilityOperationService operationService) {
		this.operationService = operationService;
	}

	@PostMapping
	public CapabilityOperationService.OperationView create(
			@RequestBody CapabilityOperationService.OperationCreateRequest request,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.dsh(authentication);
		return operationService.createDshOperation(request, principal);
	}

	@GetMapping
	public List<CapabilityOperationService.OperationView> list(Authentication authentication) {
		AuthPrincipal principal = AuthGuards.dsh(authentication);
		return operationService.listDshOperations(principal);
	}

	@GetMapping("/{id}")
	public CapabilityOperationService.OperationView get(@PathVariable UUID id,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.dsh(authentication);
		return operationService.getDshOperation(id, principal);
	}
}
