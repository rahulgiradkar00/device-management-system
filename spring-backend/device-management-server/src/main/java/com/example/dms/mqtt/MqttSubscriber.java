package com.example.dms.mqtt;

import com.example.dms.model.DeviceHeartbeat;
import com.example.dms.service.DeviceService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.integration.mqtt.support.MqttHeaders;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;

@Component
public class MqttSubscriber {
    private static final Logger log = LoggerFactory.getLogger(MqttSubscriber.class);

    private final ObjectMapper objectMapper;
    private final DeviceService deviceService;

    public MqttSubscriber(ObjectMapper objectMapper, DeviceService deviceService) {
        this.objectMapper = objectMapper;
        this.deviceService = deviceService;
    }

    public void handleInbound(Message<?> message) {
        String topic = String.valueOf(message.getHeaders().get(MqttHeaders.RECEIVED_TOPIC));
        String payload = String.valueOf(message.getPayload());

        try {
            if (topic.matches("^devices/[^/]+/heartbeat$")) {
                DeviceHeartbeat hb = objectMapper.readValue(payload, DeviceHeartbeat.class);
                if (hb.getDeviceId() == null || hb.getDeviceId().isBlank()) {
                    hb.setDeviceId(extractDeviceId(topic));
                }
                deviceService.upsertHeartbeat(hb);
                return;
            }

            if (topic.matches("^devices/[^/]+/info$")) {
                String deviceId = extractDeviceId(topic);
                JsonNode json = objectMapper.readTree(payload);
                deviceService.storeDeviceInfo(deviceId, json);
                return;
            }

            if (topic.matches("^devices/[^/]+/response$")) {
                // Reserved for future commands; keep for completeness.
                log.info("Device response topic={} payload={}", topic, payload);
                return;
            }

            log.debug("Ignoring topic={} payload={}", topic, payload);
        } catch (Exception e) {
            log.warn("Failed processing MQTT message topic={} payload={}", topic, payload, e);
        }
    }

    private String extractDeviceId(String topic) {
        // devices/{deviceId}/heartbeat|info|response
        String[] parts = topic.split("/");
        return parts.length >= 2 ? parts[1] : "unknown";
    }
}

