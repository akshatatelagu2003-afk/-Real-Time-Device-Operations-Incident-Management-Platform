package com.deviceops.dto;

import com.deviceops.model.enums.IncidentStatus;
import com.deviceops.model.enums.Severity;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class IncidentDTOs {
    private IncidentDTOs() {}

    public record IncidentActionRequest(
        @Size(max = 600, message = "Notes must be at most 600 characters")
        String notes
    ) {}

    public record IncidentResponse(
        Long id,
        String incidentCode,
        String deviceId,
        String deviceName,
        String deviceLocation,
        Long ruleId,
        String ruleName,
        String triggerEventId,
        String incidentType,
        String title,
        String description,
        Severity severity,
        IncidentStatus status,
        int occurrenceCount,
        String lastTriggerValue,
        Instant createdAt,
        Instant lastTriggeredAt,
        String acknowledgedBy,
        Instant acknowledgedAt,
        String resolvedBy,
        Instant resolvedAt,
        String resolutionNotes
    ) {}
}
