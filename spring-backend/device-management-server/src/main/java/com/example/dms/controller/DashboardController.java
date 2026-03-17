package com.example.dms.controller;

import com.example.dms.service.DeviceService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@Controller
public class DashboardController {
    private final DeviceService deviceService;

    public DashboardController(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    @GetMapping({"/", "/devices"})
    public String devices(Model model) {
        model.addAttribute("devices", deviceService.listDevices());
        return "devices";
    }

    @GetMapping("/devices/{deviceId}")
    public String deviceDetails(@PathVariable String deviceId, Model model) {
        model.addAttribute("deviceId", deviceId);
        model.addAttribute("device", deviceService.getDevice(deviceId).orElse(null));
        model.addAttribute("lastInfo", deviceService.getLastDeviceInfo(deviceId).orElse(null));
        return "device-details";
    }
}

