## Device Management System (MQTT)

Monorepo containing:

- `spring-backend/device-management-server`: Spring Boot 3 (Java 17) backend with MQTT, REST, WebSocket (STOMP), and Thymeleaf dashboard.
- `android-device-agent/`: Android Gradle project containing:
  - `device-agent`: reusable Android **library** module (Kotlin, minSdk 21) providing `DeviceAgentManager`.
  - `sample-app`: sample Android app integrating the library.
- `mqtt-broker/`: Mosquitto broker config (Docker Compose).

### MQTT topics

Devices publish:

- `devices/{deviceId}/heartbeat`
- `devices/{deviceId}/info`
- `devices/{deviceId}/response`

Server publishes:

- `server/{deviceId}/command`

### Run Mosquitto broker (recommended)

Install Docker, then:

```bash
cd device-management-system/mqtt-broker
docker compose up -d
```

Broker listens on:

- `tcp://localhost:1883`
- WebSocket (optional, for MQTT over WS): `ws://localhost:9001`

### Run Spring Boot backend

```bash
cd device-management-system/spring-backend/device-management-server
mvn spring-boot:run
```

Open dashboard:

- `http://localhost:8080/devices`

### Run Android sample app

Open `device-management-system/android-device-agent/` in Android Studio and run `sample-app`.

In the sample app, set:

- `deviceId` like `DEV001`
- `stationId` like `ST01`
- `mqttBrokerUrl` like `tcp://10.0.2.2:1883` (Android emulator -> host)

If running on a real device on the same LAN, use your host IP, e.g. `tcp://192.168.1.10:1883`.

### Android 14+ note (important)

The original `org.eclipse.paho:org.eclipse.paho.android.service` artifact is not Android 13/14 compatible due to broadcast receiver registration changes.
This repo uses the maintained fork `com.github.hannesa2:paho.mqtt.android` to avoid runtime crashes like:
`SecurityException: One of RECEIVER_EXPORTED or RECEIVER_NOT_EXPORTED ...`

### Verify MQTT traffic (optional)

If you have `mosquitto_sub` locally:

```bash
mosquitto_sub -h localhost -t 'devices/+/heartbeat' -v
mosquitto_sub -h localhost -t 'devices/+/info' -v
```

### Notes / assumptions

- No database: backend stores device status and last received device info in-memory.
- Web UI updates are pushed via WebSocket/STOMP.
- Device details page renders device info sections dynamically from JSON.

