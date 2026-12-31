package com.deviceops.model.entity;

import com.deviceops.model.enums.EventType;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
    name = "device_events",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_device_events_event_id", columnNames = "event_id")
    },
    indexes = {
        @Index(name = "idx_events_device_id", columnList = "device_id"),
        @Index(name = "idx_events_type", columnList = "event_type"),
        @Index(name = "idx_events_timestamp", columnList = "event_timestamp"),
        @Index(name = "idx_events_received_at", columnList = "received_at")
    }
)
public class DeviceEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, length = 100)
    private String eventId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_pk", nullable = false, foreignKey = @ForeignKey(name = "fk_events_device"))
    private Device device;

    @Column(name = "device_id", nullable = false, length = 64)
    private String deviceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 20)
    private EventType eventType;

    @Column(name = "event_timestamp", nullable = false)
    private Instant eventTimestamp;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column
    private Double temperature;

    @Column(name = "is_delayed", nullable = false)
    private boolean delayed = false;

    @Column(name = "out_of_order", nullable = false)
    private boolean outOfOrder = false;

    @Column(name = "delay_ms", nullable = false)
    private long delayMs = 0L;

    @PrePersist
    void onCreate() {
        if (this.receivedAt == null) {
            this.receivedAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }

    public Device getDevice() { return device; }
    public void setDevice(Device device) { this.device = device; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public EventType getEventType() { return eventType; }
    public void setEventType(EventType eventType) { this.eventType = eventType; }

    public Instant getEventTimestamp() { return eventTimestamp; }
    public void setEventTimestamp(Instant eventTimestamp) { this.eventTimestamp = eventTimestamp; }

    public Instant getReceivedAt() { return receivedAt; }
    public void setReceivedAt(Instant receivedAt) { this.receivedAt = receivedAt; }

    public String getPayload() { return payload; }
    public void setPayload(String payload) { this.payload = payload; }

    public Double getTemperature() { return temperature; }
    public void setTemperature(Double temperature) { this.temperature = temperature; }

    public boolean isDelayed() { return delayed; }
    public void setDelayed(boolean delayed) { this.delayed = delayed; }

    public boolean isOutOfOrder() { return outOfOrder; }
    public void setOutOfOrder(boolean outOfOrder) { this.outOfOrder = outOfOrder; }

    public long getDelayMs() { return delayMs; }
    public void setDelayMs(long delayMs) { this.delayMs = delayMs; }
}
