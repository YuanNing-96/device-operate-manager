package dev.dom.server.device;

import java.util.List;

import dev.dom.server.auth.AuthGuards;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dsh/devices")
public class DshDeviceController {

	private final DeviceService deviceService;

	public DshDeviceController(DeviceService deviceService) {
		this.deviceService = deviceService;
	}

	@GetMapping
	public List<DeviceService.DshDeviceView> list(Authentication authentication) {
		AuthGuards.dsh(authentication);
		return deviceService.listDshDevices();
	}
}
