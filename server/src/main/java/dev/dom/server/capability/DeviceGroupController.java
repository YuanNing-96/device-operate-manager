package dev.dom.server.capability;

import java.util.List;
import java.util.UUID;

import dev.dom.server.auth.AuthGuards;
import dev.dom.server.auth.AuthPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/device-groups")
public class DeviceGroupController {

	private final CapabilityService capabilityService;

	public DeviceGroupController(CapabilityService capabilityService) {
		this.capabilityService = capabilityService;
	}

	@GetMapping
	public List<CapabilityService.GroupView> list() {
		return capabilityService.listGroups();
	}

	@PostMapping
	public CapabilityService.GroupView create(@RequestBody CapabilityService.GroupRequest request,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return capabilityService.createGroup(request, principal);
	}

	@GetMapping("/{id}")
	public CapabilityService.GroupView get(@PathVariable UUID id) {
		return capabilityService.getGroup(id);
	}

	@DeleteMapping("/{id}")
	public void delete(@PathVariable UUID id, Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		capabilityService.deleteGroup(id, principal);
	}

	@PostMapping("/{id}/members")
	public CapabilityService.GroupView addMember(@PathVariable UUID id,
			@RequestBody CapabilityService.GroupMemberRequest request, Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return capabilityService.addGroupMember(id, request == null ? null : request.deviceId(), principal);
	}

	@DeleteMapping("/{id}/members/{deviceId}")
	public CapabilityService.GroupView removeMember(@PathVariable UUID id, @PathVariable UUID deviceId,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return capabilityService.removeGroupMember(id, deviceId, principal);
	}

	@PutMapping("/{id}/capabilities/{capabilityKey}")
	public CapabilityService.GroupView putPolicy(@PathVariable UUID id, @PathVariable String capabilityKey,
			@RequestBody CapabilityService.CapabilityPolicyRequest request, Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return capabilityService.putGroupPolicy(id, capabilityKey, request, principal);
	}

	@DeleteMapping("/{id}/capabilities/{capabilityKey}")
	public CapabilityService.GroupView removePolicy(@PathVariable UUID id, @PathVariable String capabilityKey,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return capabilityService.removeGroupPolicy(id, capabilityKey, principal);
	}
}
