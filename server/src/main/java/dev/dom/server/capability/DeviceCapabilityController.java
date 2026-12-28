package dev.dom.server.capability;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.dom.server.auth.AuthGuards;
import dev.dom.server.auth.AuthPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/devices/{deviceId}")
public class DeviceCapabilityController {

	private final CapabilityService capabilityService;
	private final DeviceCapabilityOverviewService overviewService;
	private final CapabilityResultConfigService resultConfigService;
	private final CapabilityLimitService limitService;

	public DeviceCapabilityController(CapabilityService capabilityService,
			DeviceCapabilityOverviewService overviewService,
			CapabilityResultConfigService resultConfigService,
			CapabilityLimitService limitService) {
		this.capabilityService = capabilityService;
		this.overviewService = overviewService;
		this.resultConfigService = resultConfigService;
		this.limitService = limitService;
	}

	@GetMapping("/capability-policies")
	public List<CapabilityService.PolicyView> listDevicePolicies(@PathVariable UUID deviceId) {
		return capabilityService.listDevicePolicies(deviceId);
	}

	@PutMapping("/capability-policies/{capabilityKey}")
	public CapabilityService.PolicyView putDevicePolicy(@PathVariable UUID deviceId,
			@PathVariable String capabilityKey, @RequestBody CapabilityService.CapabilityPolicyRequest request,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return capabilityService.putDevicePolicy(deviceId, capabilityKey, request, principal);
	}

	@DeleteMapping("/capability-policies/{capabilityKey}")
	public void removeDevicePolicy(@PathVariable UUID deviceId, @PathVariable String capabilityKey,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		capabilityService.removeDevicePolicy(deviceId, capabilityKey, principal);
	}

	@GetMapping("/effective-capabilities")
	public List<CapabilityService.EffectiveCapabilityView> effective(@PathVariable UUID deviceId) {
		return capabilityService.effectiveCapabilities(deviceId);
	}

	@GetMapping("/capabilities")
	public List<DeviceCapabilityOverviewService.DeviceCapabilityView> capabilities(
			@PathVariable UUID deviceId) {
		return overviewService.list(deviceId);
	}

	@PutMapping("/capabilities/{capabilityKey}/result-config")
	public Map<String, Object> saveResultConfig(@PathVariable UUID deviceId,
			@PathVariable String capabilityKey, @RequestBody ResultConfigRequest request,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		String version = request == null ? null : request.capabilityVersion();
		if (version == null || version.isBlank()) {
			version = capabilityService.latestActiveVersion(capabilityKey).version();
		}
		Map<String, Object> config = resultConfigService.saveConfig(deviceId, capabilityKey,
			version, request == null ? null : request.config(), principal);
		return Map.of("capabilityKey", capabilityKey, "capabilityVersion", version,
			"config", config);
	}

	@GetMapping("/capabilities/{capabilityKey}/limits")
	public CapabilityLimitService.LimitView limits(@PathVariable UUID deviceId,
			@PathVariable String capabilityKey) {
		return limitService.describe(deviceId, capabilityKey);
	}

	@PutMapping("/capabilities/{capabilityKey}/input-limits")
	public CapabilityLimitService.LimitView saveInputLimits(@PathVariable UUID deviceId,
			@PathVariable String capabilityKey,
			@RequestBody CapabilityLimitService.SaveInputLimitsRequest request,
			Authentication authentication) {
		AuthPrincipal principal = AuthGuards.human(authentication);
		return limitService.saveInputLimits(deviceId, capabilityKey, request, principal);
	}

	public record ResultConfigRequest(String capabilityVersion, Map<String, Object> config) {
	}
}
