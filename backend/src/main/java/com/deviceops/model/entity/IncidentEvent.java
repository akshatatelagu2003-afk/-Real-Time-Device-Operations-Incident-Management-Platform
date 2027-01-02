package com.deviceops.model.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
    name = "incident_events",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_incident_events_pair", columnNames = {"incident_id", "event_id"})
    },
    indexes = {
        @Index(name = "idx_incident_events_incident", columnList = "incident_id, linked_at"),
        @Index(name = "idx_incident_events_event", columnList = "event_id")
    }
)
public class IncidentEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "incident_id", nullable = false)
    private Long incidentId;

    @Column(name = "event_id", nullable = false, length = 100)
    private String eventId;

    @Column(name = "event_type", length = 32)
    private String eventType;

    @Column(name = "event_timestamp")
    private Instant eventTimestamp;

    @Column(name = "trigger_value", length = 120)
    private String triggerValue;

    @Column(name = "linked_at", nullable = false, updatable = false)
    private Instant linkedAt;

    @PrePersist
    protected void onCreate() {
        if (this.linkedAt == null) {
            this.linkedAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getIncidentId() { return incidentId; }
    public void setIncidentId(Long incidentId) { this.incidentId = incidentId; }

    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }

    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }

    public Instant getEventTimestamp() { return eventTimestamp; }
    public void setEventTimestamp(Instant eventTimestamp) { this.eventTimestamp = eventTimestamp; }

    public String getTriggerValue() { return triggerValue; }
    public void setTriggerValue(String triggerValue) { this.triggerValue = triggerValue; }

    public Instant getLinkedAt() { return linkedAt; }
    public void setLinkedAt(Instant linkedAt) { this.linkedAt = linkedAt; }
}
