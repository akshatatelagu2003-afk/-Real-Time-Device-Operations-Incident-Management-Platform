package com.deviceops.service;

import com.deviceops.dto.IncidentDTOs;
import com.deviceops.exception.ApiException;
import com.deviceops.model.entity.Incident;
import com.deviceops.model.entity.IncidentEvent;
import com.deviceops.model.enums.IncidentStatus;
import com.deviceops.model.enums.Severity;
import com.deviceops.repository.IncidentEventRepository;
import com.deviceops.repository.IncidentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class IncidentService {

    private static final Logger log = LoggerFactory.getLogger(IncidentService.class);

    private final IncidentRepository incidentRepository;
    private final IncidentEventRepository incidentEventRepository;
    private final LiveUpdatePublisher publisher;

    public IncidentService(
        IncidentRepository incidentRepository,
        IncidentEventRepository incidentEventRepository,
        LiveUpdatePublisher publisher
    ) {
        this.incidentRepository = incidentRepository;
        this.incidentEventRepository = incidentEventRepository;
        this.publisher = publisher;
    }

    @Transactional(readOnly = true)
    public List<IncidentDTOs.IncidentResponse> listIncidents(
        IncidentStatus status,
        Severity severity,
        String deviceId,
        int limit
    ) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        String normalizedDevice = (deviceId != null && !deviceId.isBlank()) ? deviceId.trim() : null;
        return incidentRepository.findFiltered(status, severity, normalizedDevice, PageRequest.of(0, safeLimit))
            .stream()
            .map(IncidentService::toResponse)
            .toList();
    }

    @Transactional(readOnly = true)
    public IncidentDTOs.IncidentResponse getIncident(Long id) {
        return toResponse(findById(id));
    }

    @Transactional(readOnly = true)
    public List<IncidentEvent> listIncidentEvents(Long id) {
        findById(id);
        return incidentEventRepository.findByIncidentIdOrderByLinkedAtDesc(id);
    }

    @Transactional
    public IncidentDTOs.IncidentResponse acknowledgeIncident(Long id, String operatorUsername, String notes) {
        Incident incident = findById(id);

        if (incident.getStatus() == IncidentStatus.RESOLVED) {
            throw ApiException.conflict("Cannot acknowledge an incident that is already RESOLVED");
        }
        if (incident.getStatus() == IncidentStatus.ACKNOWLEDGED) {
            throw ApiException.conflict("Incident is already ACKNOWLEDGED");
        }

        incident.setStatus(IncidentStatus.ACKNOWLEDGED);
        incident.setAcknowledgedBy(operatorUsername);
        incident.setAcknowledgedAt(Instant.now());
        if (notes != null && !notes.isBlank()) {
            incident.setResolutionNotes(notes.trim());
        }

        incident = incidentRepository.save(incident);
        IncidentDTOs.IncidentResponse response = toResponse(incident);
        log.info("Incident {} acknowledged by {}", incident.getIncidentCode(), operatorUsername);
        publisher.publish("INCIDENT_UPDATED", response);
        return response;
    }

    @Transactional
    public IncidentDTOs.IncidentResponse resolveIncident(Long id, String operatorUsername, String notes) {
        Incident incident = findById(id);

        if (incident.getStatus() == IncidentStatus.RESOLVED) {
            throw ApiException.conflict("Incident is already RESOLVED");
        }

        Instant now = Instant.now();
        incident.setStatus(IncidentStatus.RESOLVED);
        if (incident.getAcknowledgedBy() == null) {
            incident.setAcknowledgedBy(operatorUsername);
            incident.setAcknowledgedAt(now);
        }
        incident.setResolvedBy(operatorUsername);
        incident.setResolvedAt(now);
        if (notes != null && !notes.isBlank()) {
            incident.setResolutionNotes(notes.trim());
        }
        // Clear active dedup key so future violations can open a new incident
        incident.setActiveDedupKey(null);

        incident = incidentRepository.save(incident);
        IncidentDTOs.IncidentResponse response = toResponse(incident);
        log.info("Incident {} resolved by {}", incident.getIncidentCode(), operatorUsername);
        publisher.publish("INCIDENT_UPDATED", response);
        return response;
    }

    private Incident findById(Long id) {
        return incidentRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("Incident not found with id: " + id));
    }

    public static IncidentDTOs.IncidentResponse toResponse(Incident incident) {
        return new IncidentDTOs.IncidentResponse(
            incident.getId(),
            incident.getIncidentCode(),
            incident.getDeviceId(),
            incident.getDevice() != null ? incident.getDevice().getDeviceName() : incident.getDeviceId(),
            incident.getDevice() != null ? incident.getDevice().getLocation() : "",
            incident.getRule() != null ? incident.getRule().getId() : null,
            incident.getRule() != null ? incident.getRule().getName() : "System Rule",
            incident.getTriggerEventId(),
            incident.getIncidentType(),
            incident.getTitle(),
            incident.getDescription(),
            incident.getSeverity(),
            incident.getStatus(),
            incident.getOccurrenceCount(),
            incident.getLastTriggerValue(),
            incident.getCreatedAt(),
            incident.getLastTriggeredAt(),
            incident.getAcknowledgedBy(),
            incident.getAcknowledgedAt(),
            incident.getResolvedBy(),
            incident.getResolvedAt(),
            incident.getResolutionNotes()
        );
    }
}
