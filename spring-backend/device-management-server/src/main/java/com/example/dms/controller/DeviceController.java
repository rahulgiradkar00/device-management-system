package com.example.dms.controller;

import com.example.dms.mqtt.MqttPublisher;
import com.example.dms.model.DeviceStatus;
import com.example.dms.service.DeviceService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class DeviceController {
    private final DeviceService deviceService;
    private final MqttPublisher mqttPublisher;
    private final ObjectMapper objectMapper;

    public DeviceController(DeviceService deviceService, MqttPublisher mqttPublisher, ObjectMapper objectMapper) {
        this.deviceService = deviceService;
        this.mqttPublisher = mqttPublisher;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/devices")
    public List<DeviceStatus> listDevices() {
        return deviceService.listDevices();
    }

    @GetMapping("/devices/{deviceId}")
    public ResponseEntity<DeviceStatus> getDevice(@PathVariable String deviceId) {
        return deviceService.getDevice(deviceId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/devices/{deviceId}/info")
    public ResponseEntity<JsonNode> getLastDeviceInfo(@PathVariable String deviceId) {
        return deviceService.getLastDeviceInfo(deviceId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/devices/{deviceId}/request-info")
    public ResponseEntity<Map<String, Object>> requestDeviceInfo(@PathVariable String deviceId) throws Exception {
        String topic = "server/" + deviceId + "/command";
        String payload = objectMapper.writeValueAsString(Map.of(
                "command", "GET_DEVICE_INFO",
                "timestamp", Instant.now().toString()
        ));
        mqttPublisher.publish(topic, payload);
        return ResponseEntity.ok(Map.of("requested", true, "deviceId", deviceId));
    }
}

