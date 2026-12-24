package dev.dom.server.device;

import java.util.List;

import dev.dom.server.auth.AuthGuards;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/machine/devices")
public class MachineDeviceController {

	private final DeviceService deviceService;

	public MachineDeviceController(DeviceService deviceService) {
		this.deviceService = deviceService;
	}

	@GetMapping
	public List<DeviceService.MachineDeviceView> list(Authentication authentication) {
		AuthGuards.machine(authentication);
		return deviceService.listMachineDevices();
	}
}
