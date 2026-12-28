package dev.dom.server.signing;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/signing")
public class SigningController {

	private final SigningService signingService;

	public SigningController(SigningService signingService) {
		this.signingService = signingService;
	}

	@GetMapping("/public-key")
	public SigningService.PublicKeyView publicKey() {
		return signingService.publicKeyView();
	}
}
