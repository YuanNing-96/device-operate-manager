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
@RequestMapping("/api")
public class CapabilityOperationController {

	private final CapabilityOperationService operationService;

	public CapabilityOperationController(CapabilityOperationService operationService) {
		this.operationService = operationService;
	}

	@PostMapping("/operations")
	public CapabilityOperationService.OperationView direct(@RequestBody CapabilityOperationService.OperationCreateRequest request,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return operationService.createHumanOperation(request, principal);
	}

	@GetMapping("/operations")
	public List<CapabilityOperationService.OperationView> list() {
		return operationService.listOperations();
	}

	@GetMapping("/operations/{id}")
	public CapabilityOperationService.OperationView get(@PathVariable UUID id) {
		return operationService.getOperation(id);
	}

	@PostMapping("/operations/{id}/approve")
	public CapabilityOperationService.OperationView approve(@PathVariable UUID id,
			@RequestBody CapabilityOperationService.ApprovalRequest request, Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return operationService.approve(id, request, principal);
	}

	@PostMapping("/operations/{id}/reject")
	public CapabilityOperationService.OperationView reject(@PathVariable UUID id,
			@RequestBody CapabilityOperationService.RejectRequest request, Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return operationService.reject(id, request, principal);
	}

	@GetMapping("/consents")
	public List<CapabilityOperationService.ConsentView> consents() {
		return operationService.listConsents();
	}

	@PostMapping("/consents/{id}/revoke")
	public CapabilityOperationService.ConsentView revokeConsent(@PathVariable UUID id,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return operationService.revokeConsent(id, principal);
	}
}
