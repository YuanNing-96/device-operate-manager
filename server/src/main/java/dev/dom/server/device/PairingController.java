package dev.dom.server.device;

import java.util.Map;

import dev.dom.server.auth.AuthGuards;
import dev.dom.server.auth.AuthPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pairing-codes")
public class PairingController {

	private final PairingService pairingService;

	public PairingController(PairingService pairingService) {
		this.pairingService = pairingService;
	}

	@PostMapping
	public Map<String, Object> create(@RequestBody CreatePairingRequest request, Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		PairingService.PairingCode result = pairingService.createPairingCode(principal.id(), request.label());
		return Map.of("code", result.code(), "expiresAt", result.expiresAt(), "label",
			result.label() == null ? "" : result.label());
	}

	public record CreatePairingRequest(String label) {
	}
}
