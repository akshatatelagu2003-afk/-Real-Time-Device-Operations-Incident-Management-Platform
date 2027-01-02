package com.deviceops.controller;

import com.deviceops.dto.EventDTOs;
import com.deviceops.dto.EventDTOs.IngestEventRequest;
import com.deviceops.model.enums.EventType;
import com.deviceops.service.EventIngestionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/events")
@Validated
public class EventController {

    private final EventIngestionService eventService;

    public EventController(EventIngestionService eventService) {
        this.eventService = eventService;
    }

    @PostMapping
    public ResponseEntity<EventDTOs.IngestEventResult> ingestEvent(
        @Valid @RequestBody EventDTOs.IngestEventRequest request
    ) {
        EventDTOs.IngestEventResult result = eventService.ingestEvent(request);
        HttpStatus status = result.duplicate() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result);
    }

    @PostMapping("/batch")
    public ResponseEntity<EventDTOs.BatchIngestResponse> ingestBatch(
        @RequestBody
        @NotEmpty(message = "Batch event list cannot be empty")
        @Size(max = 100, message = "Batch size cannot exceed 100 events")
        List<@Valid IngestEventRequest> requests
    ) {
        return ResponseEntity.ok(eventService.ingestBatch(requests));
    }

    @GetMapping
    public ResponseEntity<List<EventDTOs.EventResponse>> listEvents(
        @RequestParam(required = false) String deviceId,
        @RequestParam(required = false) EventType eventType,
        @RequestParam(defaultValue = "50") int limit
    ) {
        return ResponseEntity.ok(eventService.listRecentEvents(deviceId, eventType, limit));
    }

    @GetMapping("/{eventId}")
    public ResponseEntity<EventDTOs.EventResponse> getEvent(@PathVariable String eventId) {
        return ResponseEntity.ok(eventService.getByEventId(eventId));
    }
}
