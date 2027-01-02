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
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;

@Service
public class SingleEventProcessorService {

    private static final Logger log = LoggerFactory.getLogger(SingleEventProcessorService.class);
    private static final int MAX_PAYLOAD_BYTES = 16 * 1024;

    private final DeviceRepository deviceRepository;
    private final DeviceEventRepository eventRepository;
    private final RuleEngineService ruleEngineService;
    private final LiveUpdatePublisher publisher;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNewTx;
    private final long delayThresholdMs;
    private final long maxFutureSkewSeconds;

    public SingleEventProcessorService(
        DeviceRepository deviceRepository,
        DeviceEventRepository eventRepository,
        RuleEngineService ruleEngineService,
        LiveUpdatePublisher publisher,
        ObjectMapper objectMapper,
        PlatformTransactionManager transactionManager,
        @Value("${app.events.delay-threshold-ms:30000}") long delayThresholdMs,
        @Value("${app.events.max-future-skew-seconds:300}") long maxFutureSkewSeconds
    ) {
        this.deviceRepository = deviceRepository;
        this.eventRepository = eventRepository;
        this.ruleEngineService = ruleEngineService;
        this.publisher = publisher;
        this.objectMapper = objectMapper;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.delayThresholdMs = delayThresholdMs;
        this.maxFutureSkewSeconds = maxFutureSkewSeconds;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public EventDTOs.IngestEventResult processSingle(EventDTOs.IngestEventRequest request) {
        String eventId = request.eventId().trim();
        String deviceId = request.deviceId().trim().toUpperCase(Locale.ROOT);
        Instant receivedAt = Instant.now();

        if (request.eventTimestamp().isAfter(receivedAt.plusSeconds(maxFutureSkewSeconds))) {
            throw ApiException.badRequest(
                "Event timestamp is more than " + maxFutureSkewSeconds + " seconds in the future"
            );
        }

        if (eventRepository.existsByEventId(eventId)) {
            log.info("Duplicate event ignored: eventId={} deviceId={}", eventId, deviceId);
            return new EventDTOs.IngestEventResult(
                "DUPLICATE", true, eventId, deviceId, false, false, 0,
                "Duplicate event ignored; eventId was already processed", null
            );
        }

        Device device = deviceRepository.findByDeviceId(deviceId)
            .orElseThrow(() -> ApiException.notFound("Device '" + deviceId + "' is not registered"));

        Double temperature = extractAndValidateTemperature(request.eventType(), request.payload());
        validateErrorPayload(request.eventType(), request.payload());

        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(request.payload());
        } catch (JsonProcessingException e) {
            throw ApiException.badRequest("Event payload could not be serialized as JSON");
        }
        if (payloadJson.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
            throw ApiException.badRequest("Event payload exceeds maximum allowed size of 16 KB");
        }

        long delayMs = Math.max(0L, Duration.between(request.eventTimestamp(), receivedAt).toMillis());
        boolean isDelayed = delayMs > delayThresholdMs;
        boolean isOutOfOrder = device.getLastEventTimestamp() != null
            && request.eventTimestamp().isBefore(device.getLastEventTimestamp());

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

        // Isolate insert in REQUIRES_NEW so DataIntegrityViolationException never corrupts outer Hibernate session
        DeviceEvent savedEvent;
        try {
            savedEvent = requiresNewTx.execute(status -> eventRepository.saveAndFlush(event));
        } catch (DataIntegrityViolationException e) {
            log.info("Concurrent duplicate event caught by DB constraint: eventId={}", eventId);
            return new EventDTOs.IngestEventResult(
                "DUPLICATE", true, eventId, deviceId, false, false, 0,
                "Duplicate event ignored (concurrent submission)", null
            );
        }

        boolean deviceUpdated = false;
        if (!isOutOfOrder) {
            DeviceStatus newStatus = resolveDeviceStatus(request.eventType(), temperature, request.payload());
            device.setLastEventTimestamp(request.eventTimestamp());
            device.setLastSeen(receivedAt);
            if (temperature != null) {
                device.setCurrentTemperature(temperature);
            }
            device.setStatus(newStatus);
            if (newStatus == DeviceStatus.OFFLINE) {
                if (device.getOfflineSince() == null) {
                    device.setOfflineSince(request.eventTimestamp());
                }
            } else {
                device.setOfflineSince(null);
                device.setOfflineIncidentRaised(false);
            }
            deviceRepository.save(device);
            deviceUpdated = true;
        } else {
            log.info("Out-of-order event {} accepted for audit (eventTs={} < lastEventTs={})",
                eventId, request.eventTimestamp(), device.getLastEventTimestamp());
            if (device.getStatus() == DeviceStatus.OFFLINE) {
                device.setStatus(DeviceStatus.ONLINE);
                device.setLastSeen(receivedAt);
                device.setOfflineSince(null);
                device.setOfflineIncidentRaised(false);
                deviceRepository.save(device);
                deviceUpdated = true;
            }
        }

        int incidentsTriggered = ruleEngineService.evaluateEvent(device, savedEvent, request.payload());

        EventDTOs.EventResponse eventResponse = EventIngestionService.toResponse(savedEvent);
        publisher.publish("EVENT_INGESTED", eventResponse);
        if (deviceUpdated) {
            publisher.publish("DEVICE_UPDATED", DeviceService.toResponse(device));
        }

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
                return DeviceStatus.valueOf(String.valueOf(payload.get("status")).trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // fallback below
            }
        }
        if (temperature != null && temperature > 80.0) {
            return DeviceStatus.WARNING;
        }
        return DeviceStatus.ONLINE;
    }
}
