package com.example.dms.service;

import com.example.dms.model.DeviceHeartbeat;
import com.example.dms.model.DeviceStatus;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class DeviceService {
    private final Map<String, DeviceStatus> deviceMap = new ConcurrentHashMap<>();
    private final Map<String, JsonNode> lastDeviceInfoMap = new ConcurrentHashMap<>();
    private final SimpMessagingTemplate messagingTemplate;

    public DeviceService(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    public void upsertHeartbeat(DeviceHeartbeat hb) {
        var now = Optional.ofNullable(hb.getTimestamp()).orElse(Instant.now());
        var status = new DeviceStatus(hb.getDeviceId(), hb.getStation(), hb.getStatus(), now);
        deviceMap.put(hb.getDeviceId(), status);
        messagingTemplate.convertAndSend("/topic/devices", listDevices());
        messagingTemplate.convertAndSend("/topic/device/" + hb.getDeviceId() + "/status", status);
    }

    public void storeDeviceInfo(String deviceId, JsonNode infoJson) {
        lastDeviceInfoMap.put(deviceId, infoJson);
        messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/info", infoJson);
    }

    public List<DeviceStatus> listDevices() {
        List<DeviceStatus> list = new ArrayList<>(deviceMap.values());
        list.sort(Comparator.comparing(DeviceStatus::getDeviceId));
        return list;
    }

    public Optional<DeviceStatus> getDevice(String deviceId) {
        return Optional.ofNullable(deviceMap.get(deviceId));
    }

    public Optional<JsonNode> getLastDeviceInfo(String deviceId) {
        return Optional.ofNullable(lastDeviceInfoMap.get(deviceId));
    }
}

