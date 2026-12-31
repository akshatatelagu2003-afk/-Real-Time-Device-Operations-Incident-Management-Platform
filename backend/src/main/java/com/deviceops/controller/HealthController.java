package com.deviceops.controller;

import com.deviceops.repository.DeviceRepository;
import com.deviceops.service.LiveUpdatePublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final DeviceRepository deviceRepository;
    private final LiveUpdatePublisher publisher;

    public HealthController(
        JdbcTemplate jdbcTemplate,
        DeviceRepository deviceRepository,
        LiveUpdatePublisher publisher
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.deviceRepository = deviceRepository;
        this.publisher = publisher;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> response = new LinkedHashMap<>();
        boolean dbUp = false;
        String dbError = null;
        long deviceCount = 0;

        try {
            Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            dbUp = (one != null && one == 1);
            if (dbUp) {
                deviceCount = deviceRepository.count();
            }
        } catch (Exception e) {
            dbError = e.getMessage();
        }

        response.put("status", dbUp ? "UP" : "DOWN");
        response.put("service", "device-ops-backend");
        response.put("timestamp", Instant.now().toString());
        response.put("uptimeSeconds", ManagementFactory.getRuntimeMXBean().getUptime() / 1000);
        response.put("database", dbUp ? "UP" : "DOWN");
        if (dbError != null) {
            response.put("databaseError", dbError);
        }
        response.put("registeredDevices", deviceCount);
        response.put("activeWebSocketClients", publisher.getActiveClientCount());

        return ResponseEntity.status(dbUp ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(response);
    }
}
