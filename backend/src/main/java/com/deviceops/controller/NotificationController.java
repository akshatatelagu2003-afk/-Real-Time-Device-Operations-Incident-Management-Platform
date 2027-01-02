package com.deviceops.controller;

import com.deviceops.model.entity.NotificationDelivery;
import com.deviceops.service.NotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> listRecent() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("simulateOutage", notificationService.isSimulateOutage());
        body.put("deliveries", notificationService.listRecent());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/incident/{incidentId}")
    public ResponseEntity<List<NotificationDelivery>> listByIncident(@PathVariable Long incidentId) {
        return ResponseEntity.ok(notificationService.listByIncident(incidentId));
    }

    @PostMapping("/{id}/retry")
    public ResponseEntity<NotificationDelivery> retryOne(@PathVariable Long id) {
        return ResponseEntity.ok(notificationService.retryDelivery(id));
    }

    @PostMapping("/retry-failed")
    public ResponseEntity<Map<String, Object>> retryAllFailed() {
        int succeeded = notificationService.retryAllFailed();
        return ResponseEntity.ok(Map.of("succeeded", succeeded));
    }

    @PostMapping("/simulate-outage")
    public ResponseEntity<Map<String, Object>> setSimulateOutage(@RequestBody Map<String, Boolean> body) {
        boolean enabled = Boolean.TRUE.equals(body.get("enabled"));
        notificationService.setSimulateOutage(enabled);
        return ResponseEntity.ok(Map.of("simulateOutage", notificationService.isSimulateOutage()));
    }
}
