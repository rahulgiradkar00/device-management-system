package com.example.deviceagent

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.print.PrintJobInfo
import android.print.PrintManager
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import info.mqtt.android.service.BuildConfig
import kotlinx.coroutines.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import info.mqtt.android.service.MqttAndroidClient
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.MqttMessage
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.pow

/**
 * Reusable Android library entrypoint.
 *
 * Usage:
 * DeviceAgentManager.initialize(context, "DEV001", "ST01", "tcp://10.0.2.2:1883")
 * DeviceAgentManager.start()
 */
object DeviceAgentManager {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var appContext: Context? = null

    private var deviceId: String? = null
    private var stationId: String? = null
    private var brokerUrl: String? = null

    private var client: MqttAndroidClient? = null
    private var heartbeatJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private const val QOS = 1
    private const val HEARTBEAT_INTERVAL_MS = 30_000L

    fun initialize(context: Context, deviceId: String, stationId: String, mqttBrokerUrl: String) {
        this.appContext = context.applicationContext
        this.deviceId = deviceId
        this.stationId = stationId
        this.brokerUrl = mqttBrokerUrl
    }

    fun start() {
        val ctx = requireNotNull(appContext) { "Call initialize() first" }
        val did = requireNotNull(deviceId) { "Call initialize() first" }
        val url = requireNotNull(brokerUrl) { "Call initialize() first" }

        if (client?.isConnected == true) {
            startHeartbeatLoop()
            return
        }

        val clientId = "device-agent-$did-" + UUID.randomUUID().toString()
        val mqttClient = MqttAndroidClient(ctx, url, clientId)
        client = mqttClient

        mqttClient.setCallback(object : MqttCallbackExtended {
            override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                subscribeToCommands()
                startHeartbeatLoop()
            }

            override fun connectionLost(cause: Throwable?) {
                // Heartbeat loop will naturally fail to publish; keep job running to resume after reconnect.
            }

            override fun messageArrived(topic: String?, message: MqttMessage?) {
                val t = topic ?: return
                val payload = message?.payload?.toString(Charsets.UTF_8).orEmpty()
                onCommand(t, payload,appContext)
            }

            override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
        })

        val options = MqttConnectOptions().apply {
            isAutomaticReconnect = true
            isCleanSession = true
        }

        mqttClient.connect(options, null, object : IMqttActionListener {
            override fun onSuccess(asyncActionToken: IMqttToken?) {
                subscribeToCommands()
                startHeartbeatLoop()
            }

            override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                // Caller can retry by calling start() again.
            }
        })
    }

    fun stop() {
        heartbeatJob?.cancel()
        heartbeatJob = null

        val c = client
        client = null
        if (c != null) {
            try {
                c.unregisterResources()
                c.disconnect()
                c.close()
            } catch (_: Throwable) {
            }
        }
    }

    fun sendCustomEvent(eventType: String = "CUSTOM_EVENT", payload: Map<String, String>) {
        val did = requireNotNull(deviceId) { "Call initialize() first" }
        val topic = "devices/$did/response"
        val body = json.encodeToString(
            CustomEvent(
                deviceId = did,
                type = eventType,
                payload = payload
            )
        )
        publish(topic, body)
    }

    private fun subscribeToCommands() {
        val did = deviceId ?: return
        val topic = "server/$did/command"
        try {
            client?.subscribe(topic, QOS)
        } catch (_: MqttException) {
        }
    }

    private fun startHeartbeatLoop() {
        if (heartbeatJob?.isActive == true) return
        heartbeatJob = scope.launch {
            while (isActive) {
                sendHeartbeat()
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    private fun sendHeartbeat() {
        val did = deviceId ?: return
        val sid = stationId ?: return
        val topic = "devices/$did/heartbeat"
        val body = json.encodeToString(
            Heartbeat(
                deviceId = did,
                station = sid,
                status = "online"
            )
        )
        publish(topic, body)
    }

    private fun onCommand(topic: String, payload: String, context: Context?) {
        if (!topic.endsWith("/command")) return
        if (payload.contains("GET_DEVICE_INFO", ignoreCase = true)) {
          try {
              sendDeviceInfo(context!!)
          }catch (e: Exception){
              e.printStackTrace()
          }
        }
    }

    private fun sendDeviceInfo(context: Context) {
        val did = deviceId ?: return
        val topic = "devices/$did/info"
      /*  val body = json.encodeToString(
            DeviceInfo(
                sections = listOf(
                    Section(
                        heading = "Hardware",
                        items = listOf(
                            Item(title = "RAM", value = "40%"),
                            Item(title = "ROM", value = "2GB"),
                            Item(title = "CPU", value = "35%")
                        )
                    ),
                    Section(
                        heading = "Connectivity",
                        items = listOf(
                            Item(title = "Network", value = "Connected"),
                            Item(title = "USB", value = "Disconnected")
                        )
                    )
                )
            )
        )*/
        Log.i("TAG", "Sending device info: Start")
        val body = json.encodeToString(
            DeviceInfo(
                sections = listOf(
                    buildHardwareSection(context),
                    buildBatterySection(context),
                    buildConnectivitySection(context),
                    buildUsbDevicesSection(context),
                    buildPrinterSection(context),
                    buildScannerSection(context),
                    buildNetworkServicesSection(context),
                    buildDeviceSection(context),
                    buildDisplaySection(context),
                    buildSensorSection(context),
                    buildAppSection(context),
                    buildSecuritySection(context)
                )
            )
        )
        Log.i("TAG", "Sending device info: $body")
        publish(topic, body)
    }

    private fun publish(topic: String, payload: String) {
        val c = client ?: return
        if (!c.isConnected) return
        try {
            val msg = MqttMessage(payload.toByteArray(Charsets.UTF_8)).apply {
                qos = QOS
                isRetained = false
            }
            c.publish(topic, msg)
        } catch (_: Throwable) {
        }
    }

    @Serializable
    private data class Heartbeat(
        val deviceId: String,
        val station: String,
        val status: String,
    )

    @Serializable
    private data class DeviceInfo(
        val sections: List<Section>
    )

    @Serializable
    private data class Section(
        val heading: String,
        val items: List<Item>
    )

    @Serializable
    private data class Item(
        val title: String,
        val value: String
    )

    @Serializable
    private data class CustomEvent(
        val deviceId: String,
        @SerialName("type") val type: String,
        val payload: Map<String, String>
    )

   /* private fun sendDeviceInfo(context: Context) {
        val did = deviceId ?: return
        val topic = "devices/$did/info"

        val body = json.encodeToString(
            DeviceInfo(
                sections = listOf(
                    buildHardwareSection(context),
                    buildBatterySection(context),
                    buildConnectivitySection(context),
                    buildUsbDevicesSection(context),
                    buildPrinterSection(context),
                    buildScannerSection(context),
                    buildNetworkServicesSection(context),
                    buildDeviceSection(context),
                    buildDisplaySection(context),
                    buildSensorSection(context),
                    buildAppSection(context),
                    buildSecuritySection(context)
                )
            )
        )
        Log.i("TAG", "Sending device info: $body")
        publish(topic, body)

    }*/

// ─── Hardware ────────────────────────────────────────────────────────────────

    private fun buildHardwareSection(context: Context): Section {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val usedRam = memInfo.totalMem - memInfo.availMem
        val ramPercent = ((usedRam.toDouble() / memInfo.totalMem) * 100).toInt()

        val statFs = StatFs(Environment.getDataDirectory().path)
        val usedStorage = statFs.totalBytes - statFs.availableBytes

        return Section(
            heading = "Hardware",
            items = listOf(
                Item("RAM Usage", "$ramPercent% (${ usedRam.toMb() } MB / ${ memInfo.totalMem.toMb() } MB)"),
                Item("RAM Low Memory", memInfo.lowMemory.toString()),
                Item("Storage Used", "${usedStorage.toGb()} GB / ${statFs.totalBytes.toGb()} GB"),
                Item("Storage Free", "${statFs.availableBytes.toGb()} GB"),
                Item("CPU Usage", "${readCpuUsage(context)}%"),
                Item("CPU Cores", "${Runtime.getRuntime().availableProcessors()}"),
                Item("CPU Architecture", Build.SUPPORTED_ABIS.firstOrNull() ?: "Unknown"),
                Item("Supported ABIs", Build.SUPPORTED_ABIS.joinToString(", ")),
            )
        )
    }

// ─── Battery ─────────────────────────────────────────────────────────────────

    private fun buildBatterySection(context: Context): Section {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "Unknown"

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val chargingStatus = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> "Unknown"
        }

        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)
        val chargeSource = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Adapter"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "Unplugged"
        }

        val health = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)
        val batteryHealth = when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Unknown"
        }

        val tempRaw = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val temp = if (tempRaw >= 0) "${tempRaw / 10.0}°C" else "Unknown"
        val voltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)

        return Section(
            heading = "Battery",
            items = listOf(
                Item("Level", percent),
                Item("Status", chargingStatus),
                Item("Charge Source", chargeSource),
                Item("Health", batteryHealth),
                Item("Temperature", temp),
                Item("Voltage", "${voltage}mV"),
            )
        )
    }

// ─── Connectivity ────────────────────────────────────────────────────────────

    private fun buildConnectivitySection(context: Context): Section {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNet = cm.activeNetworkInfo

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val wifiInfo = wifiManager.connectionInfo
        val wifiSsid = wifiInfo.ssid?.replace("\"", "") ?: "Unknown"
        val wifiSignal = WifiManager.calculateSignalLevel(wifiInfo.rssi, 5)
        val wifiIp = intToIpAddress(wifiInfo.ipAddress)
        val wifiSpeed = "${wifiInfo.linkSpeed} Mbps"

        val btAdapter = BluetoothAdapter.getDefaultAdapter()
        val btStatus =runCatching {
            when {
                btAdapter == null -> "Not Supported"
                btAdapter.isEnabled -> "Enabled (${btAdapter.bondedDevices.size} paired)"
                else -> "Disabled"
            }
        }.getOrElse { t->"Error: ${t.message}" }

        return Section(
            heading = "Connectivity",
            items = listOf(
                Item("Network Type", activeNet?.typeName ?: "None"),
                Item("Network Connected", (activeNet?.isConnected == true).toString()),
                Item("Wi-Fi SSID", wifiSsid),
                Item("Wi-Fi Signal", "$wifiSignal/5"),
                Item("Wi-Fi IP", wifiIp),
                Item("Wi-Fi Speed", wifiSpeed),
                Item("Wi-Fi BSSID", wifiInfo.bssid ?: "Unknown"),
                Item("Bluetooth", btStatus),
            )
        )
    }

// ─── USB Devices ─────────────────────────────────────────────────────────────

    private fun buildUsbDevicesSection(context: Context): Section {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val deviceList = usbManager.deviceList

        if (deviceList.isNullOrEmpty()) {
            return Section(heading = "USB Devices", items = listOf(Item("Status", "No USB devices connected")))
        }

        val items = mutableListOf<Item>()
        items.add(Item("Total Connected", "${deviceList.size}"))

        deviceList.values.forEachIndexed { index, device ->
            val prefix = "Device ${index + 1}"
            val deviceClass = usbClassToString(device.deviceClass)
            val hasPermission = usbManager.hasPermission(device)

            items += listOf(
                Item("$prefix Name", device.deviceName),
                Item("$prefix Product", device.productName ?: "Unknown"),
                Item("$prefix Manufacturer", device.manufacturerName ?: "Unknown"),
                Item("$prefix Class", deviceClass),
                Item("$prefix Vendor ID", "0x${device.vendorId.toString(16).uppercase()}"),
                Item("$prefix Product ID", "0x${device.productId.toString(16).uppercase()}"),
                Item("$prefix Serial", device.serialNumber ?: "N/A"),
                Item("$prefix Interfaces", "${device.interfaceCount}"),
                Item("$prefix Permission", if (hasPermission) "Granted" else "Denied"),
            )
        }

        return Section(heading = "USB Devices", items = items)
    }

// ─── Printers ────────────────────────────────────────────────────────────────

    private fun buildPrinterSection(context: Context): Section {
        val items = mutableListOf<Item>()

        // Android Print Manager
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val printers = printManager.printJobs
        items.add(Item("Active Print Jobs", "${printers.size}"))
        printers.forEachIndexed { i, job ->
            val state = when (job.info.state) {
                PrintJobInfo.STATE_QUEUED -> "Queued"
                PrintJobInfo.STATE_STARTED -> "Printing"
                PrintJobInfo.STATE_COMPLETED -> "Completed"
                PrintJobInfo.STATE_FAILED -> "Failed"
                PrintJobInfo.STATE_CANCELED -> "Cancelled"
                PrintJobInfo.STATE_BLOCKED -> "Blocked"
                else -> "Unknown"
            }
            items.add(Item("Job ${i + 1}", "${job.info.label} — $state"))
        }

        // USB-connected printers (class 7 = Printer)
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val usbPrinters = usbManager.deviceList.values.filter { it.deviceClass == UsbConstants.USB_CLASS_PRINTER }
        items.add(Item("USB Printers", "${usbPrinters.size}"))
        usbPrinters.forEachIndexed { i, device ->
            items.add(Item("Printer ${i + 1}", "${device.productName ?: device.deviceName} [${device.manufacturerName ?: "Unknown"}]"))
            items.add(Item("Printer ${i + 1} Permission", if (usbManager.hasPermission(device)) "Granted" else "Denied"))
        }

        return Section(heading = "Printers", items = items)
    }

// ─── Scanners ────────────────────────────────────────────────────────────────

    private fun buildScannerSection(context: Context): Section {
        val items = mutableListOf<Item>()
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

        // HID class (0x03) covers many scanners; also check vendor/product IDs for known scanners
        val knownScannerVendors = setOf(0x04B8, 0x04F9, 0x03F0, 0x04A9, 0x04DA) // Epson, Brother, HP, Canon, Panasonic
        val usbScanners = usbManager.deviceList.values.filter {
            it.deviceClass == UsbConstants.USB_CLASS_HID || it.vendorId in knownScannerVendors
        }

        items.add(Item("USB Scanners Detected", "${usbScanners.size}"))
        usbScanners.forEachIndexed { i, device ->
            items.add(Item("Scanner ${i + 1}", "${device.productName ?: device.deviceName}"))
            items.add(Item("Scanner ${i + 1} Vendor", device.manufacturerName ?: "0x${device.vendorId.toString(16).uppercase()}"))
            items.add(Item("Scanner ${i + 1} Serial", device.serialNumber ?: "N/A"))
            items.add(Item("Scanner ${i + 1} Permission", if (usbManager.hasPermission(device)) "Granted" else "Denied"))
        }

        if (usbScanners.isEmpty()) items.add(Item("Note", "No scanners detected via USB"))

        return Section(heading = "Scanners", items = items)
    }

// ─── Network Services (Server Up/Down) ───────────────────────────────────────

    private fun buildNetworkServicesSection(context: Context): Section {
        // Define your services here — host + port
        data class ServiceCheck(val name: String, val host: String, val port: Int)

        val services = listOf(
            ServiceCheck("Print Server", "192.168.1.100", 9100),
            ServiceCheck("Scan Server", "192.168.1.101", 8080),
            ServiceCheck("Main Server", "192.168.1.1", 80),
            ServiceCheck("Database", "192.168.1.200", 5432),
            ServiceCheck("FTP Server", "192.168.1.50", 21),
            ServiceCheck("MQTT Broker", "192.168.1.10", 1883),
        )

        val items = services.map { svc ->
            val status = isPortReachable(svc.host, svc.port, timeoutMs = 1500)
            Item(svc.name, if (status) "🟢 Online (${svc.host}:${svc.port})" else "🔴 Offline (${svc.host}:${svc.port})")
        }

        return Section(heading = "Network Services", items = items)
    }

    private fun isPortReachable(host: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (e: Exception) {
            false
        }
    }

// ─── Device Info ─────────────────────────────────────────────────────────────

    private fun buildDeviceSection(context: Context): Section {
        val uptimeMs = SystemClock.elapsedRealtime()
        val uptimeFormatted = String.format(
            "%02dh %02dm %02ds",
            uptimeMs / 3600000, (uptimeMs % 3600000) / 60000, (uptimeMs % 60000) / 1000
        )

        return Section(
            heading = "Device",
            items = listOf(
                Item("Manufacturer", Build.MANUFACTURER),
                Item("Model", Build.MODEL),
                Item("Device", Build.DEVICE),
                Item("Board", Build.BOARD),
                Item("Hardware", Build.HARDWARE),
                Item("Android Version", Build.VERSION.RELEASE),
                Item("SDK Level", Build.VERSION.SDK_INT.toString()),
                Item("Build ID", Build.ID),
                Item("Build Type", Build.TYPE),
                Item("Fingerprint", Build.FINGERPRINT.take(40) + "..."),
                Item("Uptime", uptimeFormatted),
                Item("Timezone", TimeZone.getDefault().id),
                Item("Locale", Locale.getDefault().toString()),
            )
        )
    }

// ─── Display ─────────────────────────────────────────────────────────────────

    private fun buildDisplaySection(context: Context): Section {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        wm.defaultDisplay.getMetrics(metrics)
        val refreshRate = wm.defaultDisplay.refreshRate

        return Section(
            heading = "Display",
            items = listOf(
                Item("Resolution", "${metrics.widthPixels} x ${metrics.heightPixels}"),
                Item("Density", "${metrics.densityDpi} dpi"),
                Item("Refresh Rate", "%.1f Hz".format(refreshRate)),
                Item("Screen Size", "%.2f\"".format(
                    Math.sqrt(
                        (metrics.widthPixels / metrics.xdpi).toDouble().pow(2) +
                                (metrics.heightPixels / metrics.ydpi).toDouble().pow(2)
                    )
                )),
            )
        )
    }

// ─── Sensors ─────────────────────────────────────────────────────────────────

    private fun buildSensorSection(context: Context): Section {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensors = sensorManager.getSensorList(Sensor.TYPE_ALL)
        val sensorNames = sensors.joinToString(", ") { it.name }

        return Section(
            heading = "Sensors",
            items = listOf(
                Item("Total Sensors", "${sensors.size}"),
                Item("List", sensorNames.take(200))
            )
        )
    }

// ─── App ─────────────────────────────────────────────────────────────────────

    private fun buildAppSection(context: Context): Section {
        return Section(
            heading = "Application",
            items = listOf(
                Item("Package", context.packageName),
                Item("Version Name", BuildConfig.VERSION_NAME),
                Item("Version Code", BuildConfig.VERSION_NAME.toString()),
                Item("Build Type", BuildConfig.BUILD_TYPE),
                Item("Debug Mode", BuildConfig.DEBUG.toString()),
            )
        )
    }

// ─── Security ────────────────────────────────────────────────────────────────

    private fun buildSecuritySection(context: Context): Section {
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val isLocked = keyguardManager.isKeyguardLocked
        val hasSecureLock = keyguardManager.isKeyguardSecure

        return Section(
            heading = "Security",
            items = listOf(
                Item("Screen Locked", isLocked.toString()),
                Item("Secure Lock Set", hasSecureLock.toString()),
                Item("ADB Enabled", (Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1).toString()),
                Item("Developer Mode", (Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1).toString()),
            )
        )
    }

// ─── Helpers ─────────────────────────────────────────────────────────────────

    private fun Long.toMb() = "%.1f".format(this / 1_048_576.0)
    private fun Long.toGb() = "%.2f".format(this / 1_073_741_824.0)

    private fun intToIpAddress(ip: Int): String {
        return "${ip and 0xFF}.${ip shr 8 and 0xFF}.${ip shr 16 and 0xFF}.${ip shr 24 and 0xFF}"
    }

    private fun usbClassToString(cls: Int) = when (cls) {
        UsbConstants.USB_CLASS_APP_SPEC   -> "Application Specific"
        UsbConstants.USB_CLASS_AUDIO      -> "Audio"
        UsbConstants.USB_CLASS_CDC_DATA   -> "CDC Data"
        UsbConstants.USB_CLASS_COMM       -> "Communications"
        UsbConstants.USB_CLASS_CONTENT_SEC -> "Content Security"
        UsbConstants.USB_CLASS_CSCID      -> "Smart Card"
        UsbConstants.USB_CLASS_HID        -> "HID (Scanner/Input)"
        UsbConstants.USB_CLASS_HUB        -> "USB Hub"
        UsbConstants.USB_CLASS_MASS_STORAGE -> "Mass Storage"
        UsbConstants.USB_CLASS_MISC       -> "Miscellaneous"
        UsbConstants.USB_CLASS_PER_INTERFACE -> "Per Interface"
        UsbConstants.USB_CLASS_PHYSICA    -> "Physical"
        UsbConstants.USB_CLASS_PRINTER    -> "Printer"
        UsbConstants.USB_CLASS_STILL_IMAGE -> "Still Image (Camera)"
        UsbConstants.USB_CLASS_VENDOR_SPEC -> "Vendor Specific"
        UsbConstants.USB_CLASS_VIDEO      -> "Video"
        UsbConstants.USB_CLASS_WIRELESS_CONTROLLER -> "Wireless"
        else -> "Unknown (0x${cls.toString(16).uppercase()})"
    }

    private fun readCpuUsage(context: Context): Int {
        // Method 1: /proc/self/stat (own process only — always accessible)
        return try {
            readCpuFromSelfStat()
        } catch (e: Exception) {
            try {
                // Method 2: UsageStatsManager (requires PACKAGE_USAGE_STATS permission)
                readCpuFromUsageStats(context)
            } catch (e2: Exception) {
                // Method 3: ActivityManager (basic fallback)
                readCpuFromActivityManager(context)
            }
        }
    }

    // ── Method 1: /proc/self/stat (no permission needed) ─────────────────────────
// Gives CPU time for YOUR app's process only
    private fun readCpuFromSelfStat(): Int {
        val pid = android.os.Process.myPid()

        fun readPidCpu(): Long {
            val stat = File("/proc/$pid/stat").readText().trim().split(" ")
            val utime = stat[13].toLong() // user mode ticks
            val stime = stat[14].toLong() // kernel mode ticks
            return utime + stime
        }

        val before = readPidCpu()
        val timeBefore = System.currentTimeMillis()

        Thread.sleep(400)

        val after = readPidCpu()
        val timeAfter = System.currentTimeMillis()

        val cpuTicks = after - before
        val elapsedMs = timeAfter - timeBefore

        // Convert ticks to percentage (100 ticks/sec on most Linux kernels)
        val ticksPerSec = 100L
        val elapsedTicks = elapsedMs * ticksPerSec / 1000
        return if (elapsedTicks == 0L) 0
        else ((cpuTicks.toDouble() / elapsedTicks) * 100).toInt().coerceIn(0, 100)
    }

    // ── Method 2: UsageStatsManager ──────────────────────────────────────────────
// Requires: Settings > Apps > Special Access > Usage Access — granted by user
    //@RequiresApi(Build.VERSION_CODES.LOLLIPOP_MR1)
    private fun readCpuFromUsageStats(context: Context): Int {
        val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val endTime = System.currentTimeMillis()
        val startTime = endTime - 10_000 // last 10 seconds

        val stats = usageStatsManager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY, startTime, endTime
        )

        if (stats.isNullOrEmpty()) return -1

        // Sum foreground time as a proxy for activity
        val totalForeground = stats.sumOf { it.totalTimeInForeground }
        val windowMs = endTime - startTime
        return ((totalForeground.toDouble() / windowMs) * 100).toInt().coerceIn(0, 100)
    }

    // ── Method 3: ActivityManager fallback ───────────────────────────────────────
// No CPU % available directly — reports memory pressure instead
    private fun readCpuFromActivityManager(context: Context): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        // Use RAM usage as a rough system load indicator when CPU is unavailable
        val usedRam = memInfo.totalMem - memInfo.availMem
        return ((usedRam.toDouble() / memInfo.totalMem) * 100).toInt().coerceIn(0, 100)
    }
}

