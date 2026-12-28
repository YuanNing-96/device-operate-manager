package dev.dom.server.update;

import dev.dom.server.auth.AuthGuards;
import dev.dom.server.auth.AuthPrincipal;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/agent-updates")
public class AgentUpdateController {

	private final AgentUpdateService service;

	public AgentUpdateController(AgentUpdateService service) {
		this.service = service;
	}

	@GetMapping
	public AgentUpdateService.PackageList list() {
		return service.list();
	}

	@PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public AgentUpdateService.PackageView upload(@RequestParam("package") MultipartFile packageFile,
			@RequestParam("version") String version,
			@RequestParam(value = "notes", required = false) String notes,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return service.upload(packageFile, version, notes, principal);
	}
}
