package com.deviceops.controller;

import com.deviceops.dto.IncidentDTOs;
import com.deviceops.model.entity.IncidentEvent;
import com.deviceops.model.enums.IncidentStatus;
import com.deviceops.model.enums.Severity;
import com.deviceops.security.AuthInterceptor;
import com.deviceops.service.IncidentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/incidents")
public class IncidentController {

    private final IncidentService incidentService;

    public IncidentController(IncidentService incidentService) {
        this.incidentService = incidentService;
    }

    @GetMapping
    public ResponseEntity<List<IncidentDTOs.IncidentResponse>> listIncidents(
        @RequestParam(required = false) IncidentStatus status,
        @RequestParam(required = false) Severity severity,
        @RequestParam(required = false) String deviceId,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return ResponseEntity.ok(incidentService.listIncidents(status, severity, deviceId, limit));
    }

    @GetMapping("/{id}")
    public ResponseEntity<IncidentDTOs.IncidentResponse> getIncident(@PathVariable Long id) {
        return ResponseEntity.ok(incidentService.getIncident(id));
    }

    @GetMapping("/{id}/events")
    public ResponseEntity<List<IncidentEvent>> getIncidentEvents(@PathVariable Long id) {
        return ResponseEntity.ok(incidentService.listIncidentEvents(id));
    }

    @PostMapping("/{id}/acknowledge")
    public ResponseEntity<IncidentDTOs.IncidentResponse> acknowledgeIncident(
        @PathVariable Long id,
        @Valid @RequestBody(required = false) IncidentDTOs.IncidentActionRequest request,
        HttpServletRequest httpRequest
    ) {
        String operator = String.valueOf(httpRequest.getAttribute(AuthInterceptor.ATTR_USERNAME));
        String notes = request != null ? request.notes() : null;
        return ResponseEntity.ok(incidentService.acknowledgeIncident(id, operator, notes));
    }

    @PostMapping("/{id}/resolve")
    public ResponseEntity<IncidentDTOs.IncidentResponse> resolveIncident(
        @PathVariable Long id,
        @Valid @RequestBody(required = false) IncidentDTOs.IncidentActionRequest request,
        HttpServletRequest httpRequest
    ) {
        String operator = String.valueOf(httpRequest.getAttribute(AuthInterceptor.ATTR_USERNAME));
        String notes = request != null ? request.notes() : null;
        return ResponseEntity.ok(incidentService.resolveIncident(id, operator, notes));
    }
}
