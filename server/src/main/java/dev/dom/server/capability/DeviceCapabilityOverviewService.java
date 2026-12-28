package dev.dom.server.capability;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceCapabilityOverviewService {

	private final CapabilityService capabilityService;
	private final CapabilityResultConfigService resultConfigService;

	public DeviceCapabilityOverviewService(CapabilityService capabilityService,
			CapabilityResultConfigService resultConfigService) {
		this.capabilityService = capabilityService;
		this.resultConfigService = resultConfigService;
	}

	public record LatestResultView(UUID operationId, Instant finishedAt, Map<String, Object> result) {
	}

	public record DeviceCapabilityView(
		String capabilityKey,
		String name,
		String summary,
		String version,
		String origin,
		String queryMode,
		boolean mutatesState,
		boolean requiresSudo,
		boolean sandbox,
		Map<String, Object> manifest,
		boolean effective,
		List<CapabilityService.PolicySource> sources,
		String resultKind,
		Map<String, Object> resultConfig,
		Map<String, Object> config,
		List<CapabilityResultConfigService.ResultOptionView> options,
		LatestResultView latestResult,
		Map<String, Object> dshResult) {
	}

	@Transactional(readOnly = true)
	public List<DeviceCapabilityView> list(UUID deviceId) {
		return capabilityService.listDeviceCapabilities(deviceId).stream()
			.map(info -> toView(deviceId, info))
			.toList();
	}

	private DeviceCapabilityView toView(UUID deviceId, CapabilityService.DeviceCapabilityInfo info) {
		CapabilityResultConfigSpec.Spec spec = CapabilityResultConfigSpec.fromManifest(info.manifest());
		CapabilityResultConfigService.LatestResult latest =
			resultConfigService.latestSuccess(deviceId, info.capabilityKey(), info.version());
		CapabilityResultConfigService.ResultDetails details = spec == null ? null
			: resultConfigService.describe(deviceId, info.capabilityKey(), info.version());
		if (details != null) {
			latest = details.latest();
		}
		Map<String, Object> resultConfig = spec == null ? null
			: Map.of("type", spec.type(), "mode", spec.mode(), "label", spec.label());
		return new DeviceCapabilityView(
			info.capabilityKey(),
			info.name(),
			info.summary(),
			info.version(),
			info.origin(),
			info.queryMode(),
			info.mutatesState(),
			info.requiresSudo(),
			CapabilitySandbox.isSandboxed(info.mutatesState(), info.manifest()),
			info.manifest(),
			info.effective(),
			info.sources(),
			spec == null ? "direct" : "configurable",
			resultConfig,
			details == null ? null : details.config(),
			details == null ? List.of() : details.options(),
			latest == null ? null
				: new LatestResultView(latest.operationId(), latest.finishedAt(), latest.result()),
			details == null ? latest == null ? null : latest.result() : details.processedResult());
	}
}
