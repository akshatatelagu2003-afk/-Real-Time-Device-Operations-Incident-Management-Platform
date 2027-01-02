package com.deviceops.model.entity;

import com.deviceops.model.enums.DeviceStatus;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
    name = "devices",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_devices_device_id", columnNames = "device_id")
    },
    indexes = {
        @Index(name = "idx_devices_status", columnList = "status"),
        @Index(name = "idx_devices_last_seen", columnList = "last_seen")
    }
)
public class Device {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "device_id", nullable = false, length = 64)
    private String deviceId;

    @Column(name = "device_name", nullable = false, length = 120)
    private String deviceName;

    @Column(nullable = false, length = 160)
    private String location;

    @Column(name = "device_type", nullable = false, length = 80)
    private String deviceType = "Industrial Sensor";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DeviceStatus status = DeviceStatus.OFFLINE;

    @Column(name = "current_temperature")
    private Double currentTemperature;

    @Column(name = "firmware_version", length = 40)
    private String firmwareVersion;

    @Column(name = "last_seen")
    private Instant lastSeen;

    @Column(name = "last_event_timestamp")
    private Instant lastEventTimestamp;

    @Column(name = "offline_since")
    private Instant offlineSince;

    @Column(name = "offline_incident_raised", nullable = false)
    private boolean offlineIncidentRaised = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.createdAt == null) this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getDeviceName() { return deviceName; }
    public void setDeviceName(String deviceName) { this.deviceName = deviceName; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getDeviceType() { return deviceType; }
    public void setDeviceType(String deviceType) { this.deviceType = deviceType; }

    public DeviceStatus getStatus() { return status; }
    public void setStatus(DeviceStatus status) { this.status = status; }

    public Double getCurrentTemperature() { return currentTemperature; }
    public void setCurrentTemperature(Double currentTemperature) { this.currentTemperature = currentTemperature; }

    public String getFirmwareVersion() { return firmwareVersion; }
    public void setFirmwareVersion(String firmwareVersion) { this.firmwareVersion = firmwareVersion; }

    public Instant getLastSeen() { return lastSeen; }
    public void setLastSeen(Instant lastSeen) { this.lastSeen = lastSeen; }

    public Instant getLastEventTimestamp() { return lastEventTimestamp; }
    public void setLastEventTimestamp(Instant lastEventTimestamp) { this.lastEventTimestamp = lastEventTimestamp; }

    public Instant getOfflineSince() { return offlineSince; }
    public void setOfflineSince(Instant offlineSince) { this.offlineSince = offlineSince; }

    public boolean isOfflineIncidentRaised() { return offlineIncidentRaised; }
    public void setOfflineIncidentRaised(boolean offlineIncidentRaised) { this.offlineIncidentRaised = offlineIncidentRaised; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
