package com.deviceops.service;

import com.deviceops.dto.EventDTOs;
import com.deviceops.exception.ApiException;
import com.deviceops.model.entity.DeviceEvent;
import com.deviceops.model.enums.EventType;
import com.deviceops.repository.DeviceEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Service
public class EventIngestionService {

    private static final Logger log = LoggerFactory.getLogger(EventIngestionService.class);

    private final DeviceEventRepository eventRepository;
    private final SingleEventProcessorService singleEventProcessor;
    private final Semaphore ingestionLimiter;

    public EventIngestionService(
        DeviceEventRepository eventRepository,
        SingleEventProcessorService singleEventProcessor,
        @Value("${app.events.max-concurrent-ingestions:32}") int maxConcurrentIngestions
    ) {
        this.eventRepository = eventRepository;
        this.singleEventProcessor = singleEventProcessor;
        this.ingestionLimiter = new Semaphore(Math.max(1, maxConcurrentIngestions));
    }

    public EventDTOs.IngestEventResult ingestEvent(EventDTOs.IngestEventRequest request) {
        boolean acquired = false;
        try {
            acquired = ingestionLimiter.tryAcquire(50, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
        if (!acquired) {
            log.warn("Ingestion backpressure triggered for deviceId={} eventId={}", request.deviceId(), request.eventId());
            throw ApiException.tooManyRequests("Ingestion capacity temporarily exceeded; please retry shortly");
        }
        try {
            return singleEventProcessor.processSingle(request);
        } finally {
            ingestionLimiter.release();
        }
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
    public EventDTOs.EventResponse getByEventId(String eventId) {
        DeviceEvent event = eventRepository.findByEventId(eventId.trim())
            .orElseThrow(() -> ApiException.notFound("Event not found: " + eventId));
        return toResponse(event);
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
