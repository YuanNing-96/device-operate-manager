package dev.dom.server.device;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/agent")
public class AgentEnrollmentController {

	private final PairingService pairingService;

	public AgentEnrollmentController(PairingService pairingService) {
		this.pairingService = pairingService;
	}

	@PostMapping("/enroll")
	public PairingService.EnrollResult enroll(@RequestBody PairingService.EnrollRequest request,
			HttpServletRequest http) {
		return pairingService.enroll(request, http.getRemoteAddr());
	}
}
