package com.example.dms.config;

import com.example.dms.mqtt.MqttSubscriber;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.integration.annotation.ServiceActivator;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.integration.config.EnableIntegration;
import org.springframework.integration.mqtt.core.DefaultMqttPahoClientFactory;
import org.springframework.integration.mqtt.core.MqttPahoClientFactory;
import org.springframework.integration.mqtt.inbound.MqttPahoMessageDrivenChannelAdapter;
import org.springframework.integration.mqtt.outbound.MqttPahoMessageHandler;
import org.springframework.integration.mqtt.support.DefaultPahoMessageConverter;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Configuration
@EnableIntegration
public class MqttIntegrationConfig {

    public static final String MQTT_INPUT_CHANNEL = "mqttInputChannel";
    public static final String MQTT_OUTBOUND_CHANNEL = "mqttOutboundChannel";

    @Bean
    public MqttPahoClientFactory mqttClientFactory(MqttProperties props) {
        var factory = new DefaultMqttPahoClientFactory();
        var options = new MqttConnectOptions();
        options.setServerURIs(new String[]{props.getBrokerUrl()});
        options.setAutomaticReconnect(true);
        options.setCleanSession(true);
        if (props.getUsername() != null && !props.getUsername().isBlank()) {
            options.setUserName(props.getUsername());
        }
        if (props.getPassword() != null && !props.getPassword().isBlank()) {
            options.setPassword(props.getPassword().toCharArray());
        }
        factory.setConnectionOptions(options);
        return factory;
    }

    @Bean(name = MQTT_INPUT_CHANNEL)
    public MessageChannel mqttInputChannel() {
        return new DirectChannel();
    }

    @Bean
    public MqttPahoMessageDrivenChannelAdapter mqttInbound(MqttProperties props, MqttPahoClientFactory factory) {
        String clientId = (props.getClientId() == null || props.getClientId().isBlank())
                ? "dms-server-" + UUID.randomUUID()
                : props.getClientId() + "-in-" + UUID.randomUUID();

        var adapter = new MqttPahoMessageDrivenChannelAdapter(
                clientId,
                factory,
                "devices/+/heartbeat",
                "devices/+/info",
                "devices/+/response"
        );

        adapter.setQos(props.getQos());
        var converter = new DefaultPahoMessageConverter(StandardCharsets.UTF_8.name());
        converter.setPayloadAsBytes(false);
        adapter.setConverter(converter);
        adapter.setOutputChannel(mqttInputChannel());
        return adapter;
    }

    @Bean(name = MQTT_OUTBOUND_CHANNEL)
    public MessageChannel mqttOutboundChannel() {
        return new DirectChannel();
    }

    @Bean
    @ServiceActivator(inputChannel = MQTT_OUTBOUND_CHANNEL)
    public MessageHandler mqttOutbound(MqttProperties props, MqttPahoClientFactory factory) {
        String clientId = (props.getClientId() == null || props.getClientId().isBlank())
                ? "dms-server-" + UUID.randomUUID()
                : props.getClientId() + "-out-" + UUID.randomUUID();

        var handler = new MqttPahoMessageHandler(clientId, factory);
        handler.setAsync(true);
        handler.setDefaultQos(props.getQos());
        return handler;
    }

    @Bean
    @ServiceActivator(inputChannel = MQTT_INPUT_CHANNEL)
    public MessageHandler mqttInboundHandler(MqttSubscriber subscriber) {
        return subscriber::handleInbound;
    }
}

