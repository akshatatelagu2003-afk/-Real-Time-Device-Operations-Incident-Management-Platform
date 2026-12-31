package com.deviceops.service;

import com.deviceops.dto.EventDTOs;
import com.deviceops.exception.ApiException;
import com.deviceops.model.entity.Device;
import com.deviceops.model.entity.DeviceEvent;
import com.deviceops.model.enums.DeviceStatus;
import com.deviceops.model.enums.EventType;
import com.deviceops.repository.DeviceEventRepository;
import com.deviceops.repository.DeviceRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class EventIngestionService {

    private static final Logger log = LoggerFactory.getLogger(EventIngestionService.class);

    private final DeviceRepository deviceRepository;
    private final DeviceEventRepository eventRepository;
    private final RuleEngineService ruleEngineService;
    private final LiveUpdatePublisher publisher;
    private final ObjectMapper objectMapper;
    private final long delayThresholdMs;
    private final long maxFutureSkewSeconds;

    public EventIngestionService(
        DeviceRepository deviceRepository,
        DeviceEventRepository eventRepository,
        RuleEngineService ruleEngineService,
        LiveUpdatePublisher publisher,
        ObjectMapper objectMapper,
        @Value("${app.events.delay-threshold-ms:30000}") long delayThresholdMs,
        @Value("${app.events.max-future-skew-seconds:300}") long maxFutureSkewSeconds
    ) {
        this.deviceRepository = deviceRepository;
        this.eventRepository = eventRepository;
        this.ruleEngineService = ruleEngineService;
        this.publisher = publisher;
        this.objectMapper = objectMapper;
        this.delayThresholdMs = delayThresholdMs;
        this.maxFutureSkewSeconds = maxFutureSkewSeconds;
    }

    @Transactional
    public EventDTOs.IngestEventResult ingestEvent(EventDTOs.IngestEventRequest request) {
        String eventId = request.eventId().trim();
        String deviceId = request.deviceId().trim();
        Instant receivedAt = Instant.now();

        // 1. Validate timestamp clock skew
        if (request.eventTimestamp().isAfter(receivedAt.plusSeconds(maxFutureSkewSeconds))) {
            throw ApiException.badRequest(
                "Event timestamp is more than " + maxFutureSkewSeconds + " seconds in the future"
            );
        }

        // 2. Duplicate prevention check (fast path)
        if (eventRepository.existsByEventId(eventId)) {
            log.info("Duplicate event ignored: eventId={} deviceId={}", eventId, deviceId);
            return new EventDTOs.IngestEventResult(
                "DUPLICATE",
                true,
                eventId,
                deviceId,
                false,
                false,
                0,
                "Duplicate event ignored; eventId was already processed",
                null
            );
        }

        // 3. Validate registered device
        Device device = deviceRepository.findByDeviceId(deviceId)
            .orElseThrow(() -> ApiException.notFound("Device '" + deviceId + "' is not registered"));

        // 4. Semantic payload validation & temperature extraction
        Double temperature = extractAndValidateTemperature(request.eventType(), request.payload());
        validateErrorPayload(request.eventType(), request.payload());

        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(request.payload());
        } catch (JsonProcessingException e) {
            throw ApiException.badRequest("Event payload could not be serialized as JSON");
        }

        // 5. Detect delayed and out-of-order events
        long delayMs = Math.max(0L, Duration.between(request.eventTimestamp(), receivedAt).toMillis());
        boolean isDelayed = delayMs > delayThresholdMs;
        boolean isOutOfOrder = device.getLastEventTimestamp() != null
            && request.eventTimestamp().isBefore(device.getLastEventTimestamp());

        // 6. Persist event with DB-level unique constraint safety
        DeviceEvent event = new DeviceEvent();
        event.setEventId(eventId);
        event.setDevice(device);
        event.setDeviceId(device.getDeviceId());
        event.setEventType(request.eventType());
        event.setEventTimestamp(request.eventTimestamp());
        event.setReceivedAt(receivedAt);
        event.setPayload(payloadJson);
        event.setTemperature(temperature);
        event.setDelayed(isDelayed);
        event.setOutOfOrder(isOutOfOrder);
        event.setDelayMs(delayMs);

        try {
            event = eventRepository.saveAndFlush(event);
        } catch (DataIntegrityViolationException e) {
            log.info("Concurrent duplicate event caught by DB constraint: eventId={}", eventId);
            return new EventDTOs.IngestEventResult(
                "DUPLICATE",
                true,
                eventId,
                deviceId,
                false,
                false,
                0,
                "Duplicate event ignored (concurrent submission)",
                null
            );
        }

        // 7. Update device state ONLY if event is NOT out-of-order
        boolean deviceUpdated = false;
        if (!isOutOfOrder) {
            device.setLastEventTimestamp(request.eventTimestamp());
            device.setLastSeen(receivedAt);
            device.setOfflineSince(null);
            if (temperature != null) {
                device.setCurrentTemperature(temperature);
            }
            device.setStatus(resolveDeviceStatus(request.eventType(), temperature, request.payload()));
            deviceRepository.save(device);
            deviceUpdated = true;
        } else {
            log.info("Out-of-order event {} accepted for audit (eventTs={} < lastEventTs={})",
                eventId, request.eventTimestamp(), device.getLastEventTimestamp());
            // Device is actively communicating right now even if replaying an older buffered event
            if (device.getStatus() == DeviceStatus.OFFLINE) {
                device.setStatus(DeviceStatus.ONLINE);
                device.setLastSeen(receivedAt);
                device.setOfflineSince(null);
                deviceRepository.save(device);
                deviceUpdated = true;
            }
        }

        // 8. Evaluate active rules & generate/deduplicate incidents
        int incidentsTriggered = ruleEngineService.evaluateEvent(device, event, request.payload());

        // 9. Broadcast real-time updates after transaction commit
        EventDTOs.EventResponse eventResponse = toResponse(event);
        publisher.publish("EVENT_INGESTED", eventResponse);
        if (deviceUpdated) {
            publisher.publish("DEVICE_UPDATED", DeviceService.toResponse(device));
        }

        log.debug("Ingested event {} from {} (type={}, delayed={}, outOfOrder={}, incidents={})",
            eventId, deviceId, request.eventType(), isDelayed, isOutOfOrder, incidentsTriggered);

        return new EventDTOs.IngestEventResult(
            "ACCEPTED",
            false,
            eventId,
            deviceId,
            isDelayed,
            isOutOfOrder,
            incidentsTriggered,
            isOutOfOrder
                ? "Event accepted (flagged as out-of-order; live device snapshot preserved)"
                : (isDelayed ? "Delayed event accepted and processed" : "Event accepted and processed"),
            eventResponse
        );
    }

    public EventDTOs.BatchIngestResponse ingestBatch(List<EventDTOs.IngestEventRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw ApiException.badRequest("Batch event list cannot be empty");
        }
        int accepted = 0;
        int duplicates = 0;
        int failed = 0;
        List<EventDTOs.IngestEventResult> results = new ArrayList<>();
        List<Map<String, String>> errors = new ArrayList<>();

        for (EventDTOs.IngestEventRequest req : requests) {
            try {
                EventDTOs.IngestEventResult res = ingestEvent(req);
                results.add(res);
                if (res.duplicate()) {
                    duplicates++;
                } else {
                    accepted++;
                }
            } catch (Exception ex) {
                failed++;
                errors.add(Map.of(
                    "eventId", req.eventId() != null ? req.eventId() : "unknown",
                    "error", ex.getMessage() != null ? ex.getMessage() : "Validation error"
                ));
            }
        }

        return new EventDTOs.BatchIngestResponse(requests.size(), accepted, duplicates, failed, results, errors);
    }

    @Transactional(readOnly = true)
    public List<EventDTOs.EventResponse> listRecentEvents(String deviceId, EventType eventType, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        String normalizedDevice = (deviceId != null && !deviceId.isBlank()) ? deviceId.trim() : null;
        return eventRepository.findRecentFiltered(normalizedDevice, eventType, PageRequest.of(0, safeLimit))
            .stream()
            .map(EventIngestionService::toResponse)
            .toList();
    }

    private Double extractAndValidateTemperature(EventType eventType, Map<String, Object> payload) {
        Object tempObj = payload.get("temperature");
        if (eventType == EventType.TEMPERATURE && tempObj == null) {
            throw ApiException.badRequest("TEMPERATURE events require a numeric 'temperature' field in payload");
        }
        if (tempObj == null) {
            return null;
        }
        double value;
        if (tempObj instanceof Number num) {
            value = num.doubleValue();
        } else {
            try {
                value = Double.parseDouble(String.valueOf(tempObj));
            } catch (NumberFormatException e) {
                throw ApiException.badRequest("'temperature' must be a valid numeric value");
            }
        }
        if (Double.isNaN(value) || Double.isInfinite(value) || value < -100.0 || value > 500.0) {
            throw ApiException.badRequest("'temperature' must be between -100 and 500 °C");
        }
        return value;
    }

    private void validateErrorPayload(EventType eventType, Map<String, Object> payload) {
        if (eventType == EventType.ERROR) {
            boolean hasMessage = payload.containsKey("message") && !String.valueOf(payload.get("message")).isBlank();
            boolean hasCode = payload.containsKey("errorCode") && !String.valueOf(payload.get("errorCode")).isBlank();
            if (!hasMessage && !hasCode) {
                throw ApiException.badRequest("ERROR events require 'message' or 'errorCode' in payload");
            }
        }
    }

    private DeviceStatus resolveDeviceStatus(EventType eventType, Double temperature, Map<String, Object> payload) {
        if (eventType == EventType.ERROR) {
            return DeviceStatus.ERROR;
        }
        if (eventType == EventType.STATUS && payload.get("status") != null) {
            try {
                return DeviceStatus.valueOf(String.valueOf(payload.get("status")).trim().toUpperCase());
            } catch (IllegalArgumentException ignored) {
                // fallback below
            }
        }
        if (temperature != null && temperature > 80.0) {
            return DeviceStatus.WARNING;
        }
        return DeviceStatus.ONLINE;
    }

    public static EventDTOs.EventResponse toResponse(DeviceEvent e) {
        return new EventDTOs.EventResponse(
            e.getId(),
            e.getEventId(),
            e.getDeviceId(),
            e.getEventType(),
            e.getEventTimestamp(),
            e.getReceivedAt(),
            e.getPayload(),
            e.getTemperature(),
            e.isDelayed(),
            e.isOutOfOrder(),
            e.getDelayMs()
        );
    }
}
