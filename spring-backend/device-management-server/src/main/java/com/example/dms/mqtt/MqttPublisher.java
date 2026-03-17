package com.example.dms.mqtt;

import com.example.dms.config.MqttProperties;
import org.springframework.integration.mqtt.support.MqttHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

@Component
public class MqttPublisher {
    private final MqttProperties props;
    private final org.springframework.messaging.MessageChannel mqttOutboundChannel;

    public MqttPublisher(MqttProperties props,
                         org.springframework.messaging.MessageChannel mqttOutboundChannel) {
        this.props = props;
        this.mqttOutboundChannel = mqttOutboundChannel;
    }

    public void publish(String topic, String payload) {
        Message<String> msg = MessageBuilder.withPayload(payload)
                .setHeader(MqttHeaders.TOPIC, topic)
                .setHeader(MqttHeaders.QOS, props.getQos())
                .build();
        mqttOutboundChannel.send(msg);
    }
}

