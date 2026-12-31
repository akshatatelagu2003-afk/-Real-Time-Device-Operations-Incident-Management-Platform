package com.deviceops.dto;

import com.deviceops.model.enums.EventType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class EventDTOs {
    private EventDTOs() {}

    public record IngestEventRequest(
        @NotBlank(message = "eventId is required")
        @Size(max = 100, message = "eventId must be at most 100 characters")
        String eventId,

        @NotBlank(message = "deviceId is required")
        @Size(max = 64, message = "deviceId must be at most 64 characters")
        String deviceId,

        @NotNull(message = "eventType is required")
        EventType eventType,

        @NotNull(message = "eventTimestamp is required")
        Instant eventTimestamp,

        @NotNull(message = "payload is required")
        Map<String, Object> payload
    ) {}

    public record EventResponse(
        Long id,
        String eventId,
        String deviceId,
        EventType eventType,
        Instant eventTimestamp,
        Instant receivedAt,
        String payload,
        Double temperature,
        boolean delayed,
        boolean outOfOrder,
        long delayMs
    ) {}

    public record IngestEventResult(
        String status,
        boolean duplicate,
        String eventId,
        String deviceId,
        boolean delayed,
        boolean outOfOrder,
        int incidentsTriggered,
        String message,
        EventResponse event
    ) {}

    public record BatchIngestResponse(
        int totalReceived,
        int accepted,
        int duplicates,
        int failed,
        List<IngestEventResult> results,
        List<Map<String, String>> errors
    ) {}
}
