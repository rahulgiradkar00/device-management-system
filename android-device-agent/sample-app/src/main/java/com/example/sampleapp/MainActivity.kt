package com.example.sampleapp

import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.deviceagent.DeviceAgentManager

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val deviceIdInput = findViewById<EditText>(R.id.deviceIdInput)
        val stationIdInput = findViewById<EditText>(R.id.stationIdInput)
        val brokerUrlInput = findViewById<EditText>(R.id.brokerUrlInput)
        val statusText = findViewById<TextView>(R.id.statusText)

        val startBtn = findViewById<Button>(R.id.startBtn)
        val stopBtn = findViewById<Button>(R.id.stopBtn)
        val sendEventBtn = findViewById<Button>(R.id.sendEventBtn)

        // Defaults (change as needed)

        deviceIdInput.setText(Build.MODEL)
        stationIdInput.setText("ST-01")
        brokerUrlInput.setText("tcp://mqtt-dashboard.com:1883")

        startBtn.setOnClickListener {
            val deviceId = deviceIdInput.text.toString().trim()
            val stationId = stationIdInput.text.toString().trim()
            val brokerUrl = brokerUrlInput.text.toString().trim()

            DeviceAgentManager.initialize(this, deviceId, stationId, brokerUrl)
            DeviceAgentManager.start()
            statusText.text = "Status: started (publishing heartbeat every 30s)"
        }

        stopBtn.setOnClickListener {
            DeviceAgentManager.stop()
            statusText.text = "Status: stopped"
        }

        sendEventBtn.setOnClickListener {
            DeviceAgentManager.sendCustomEvent(
                eventType = "CUSTOM_EVENT",
                payload = mapOf("hello" to "world")
            )
            statusText.text = "Status: custom event published"
        }
    }
}

