package com.example.dms.model;

import java.time.Instant;

public class DeviceStatus {
    private String deviceId;
    private String station;
    private String status;
    private Instant lastSeen;

    public DeviceStatus() {
    }

    public DeviceStatus(String deviceId, String station, String status, Instant lastSeen) {
        this.deviceId = deviceId;
        this.station = station;
        this.status = status;
        this.lastSeen = lastSeen;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getStation() {
        return station;
    }

    public void setStation(String station) {
        this.station = station;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Instant getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(Instant lastSeen) {
        this.lastSeen = lastSeen;
    }
}

