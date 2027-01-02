package com.deviceops;

import com.deviceops.model.entity.Device;
import com.deviceops.model.entity.Incident;
import com.deviceops.model.entity.Rule;
import com.deviceops.model.entity.User;
import com.deviceops.model.enums.*;
import com.deviceops.repository.*;
import com.deviceops.service.AuthService;
import com.deviceops.service.DeviceHealthMonitor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeviceOpsIntegrationTests {

    private static final String API_KEY = "test-device-key";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private DeviceRepository deviceRepository;
    @Autowired private DeviceEventRepository eventRepository;
    @Autowired private RuleRepository ruleRepository;
    @Autowired private IncidentRepository incidentRepository;
    @Autowired private IncidentEventRepository incidentEventRepository;
    @Autowired private NotificationDeliveryRepository notificationRepository;
    @Autowired private RuleEvaluationLogRepository evaluationLogRepository;
    @Autowired private AuthService authService;
    @Autowired private DeviceHealthMonitor healthMonitor;

    private String jwtToken;
    private Device device;
    private Rule tempRule;
    private Rule offlineRule;
    private Rule errorRule;

    @BeforeEach
    void setUp() throws Exception {
        incidentEventRepository.deleteAll();
        notificationRepository.deleteAll();
        evaluationLogRepository.deleteAll();
        incidentRepository.deleteAll();
        eventRepository.deleteAll();
        ruleRepository.deleteAll();
        deviceRepository.deleteAll();
        userRepository.deleteAll();

        User admin = new User();
        admin.setUsername("testadmin");
        admin.setEmail("testadmin@deviceops.io");
        admin.setFullName("Test Admin");
        admin.setPasswordHash(authService.encodePassword("secret123"));
        admin.setRole(UserRole.ADMIN);
        admin.setActive(true);
        userRepository.save(admin);

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "username", "testadmin",
                    "password", "secret123"
                ))))
            .andExpect(status().isOk())
            .andReturn();
        jwtToken = objectMapper.readTree(loginResult.getResponse().getContentAsString()).get("token").asText();

        device = new Device();
        device.setDeviceId("DEV-T01");
        device.setDeviceName("Test Turbine A");
        device.setLocation("Plant Test - Bay 1");
        device.setDeviceType("Turbine");
        device.setStatus(DeviceStatus.OFFLINE);
        device = deviceRepository.save(device);

        tempRule = new Rule();
        tempRule.setName("High Temp > 80C");
        tempRule.setRuleType(RuleType.TEMPERATURE_THRESHOLD);
        tempRule.setOperator(RuleOperator.GT);
        tempRule.setThresholdValue(80.0);
        tempRule.setSeverity(Severity.HIGH);
        tempRule.setEnabled(true);
        tempRule = ruleRepository.save(tempRule);

        offlineRule = new Rule();
        offlineRule.setName("Offline > 5 min");
        offlineRule.setRuleType(RuleType.OFFLINE_DURATION);
        offlineRule.setOperator(RuleOperator.GTE);
        offlineRule.setThresholdValue(5.0);
        offlineRule.setSeverity(Severity.MEDIUM);
        offlineRule.setEnabled(true);
        offlineRule = ruleRepository.save(offlineRule);

        errorRule = new Rule();
        errorRule.setName("Error Event Alert");
        errorRule.setRuleType(RuleType.ERROR_EVENT);
        errorRule.setOperator(RuleOperator.EQ);
        errorRule.setSeverity(Severity.HIGH);
        errorRule.setEnabled(true);
        errorRule = ruleRepository.save(errorRule);
    }

    @Test
    @DisplayName("1. Normal event ingestion updates device state and dashboard stats")
    void normalEventIngestion() throws Exception {
        Map<String, Object> event = Map.of(
            "eventId", "evt-normal-1",
            "deviceId", "DEV-T01",
            "eventType", "TEMPERATURE",
            "eventTimestamp", Instant.now().toString(),
            "payload", Map.of("temperature", 54.5, "unit", "C")
        );

        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(event)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.duplicate").value(false))
            .andExpect(jsonPath("$.incidentsTriggered").value(0));

        Device updated = deviceRepository.findByDeviceId("DEV-T01").orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(DeviceStatus.ONLINE);
        assertThat(updated.getCurrentTemperature()).isEqualTo(54.5);

        mockMvc.perform(get("/api/dashboard/stats")
                .header("Authorization", "Bearer " + jwtToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalDevices").value(1))
            .andExpect(jsonPath("$.onlineDevices").value(1))
            .andExpect(jsonPath("$.totalEvents").value(1));
    }

    @Test
    @DisplayName("2. Duplicate event received twice is safely ignored")
    void duplicateEventPrevention() throws Exception {
        String ts = Instant.now().toString();
        Map<String, Object> event = Map.of(
            "eventId", "evt-dup-100",
            "deviceId", "DEV-T01",
            "eventType", "TEMPERATURE",
            "eventTimestamp", ts,
            "payload", Map.of("temperature", 62.0)
        );
        String body = objectMapper.writeValueAsString(event);

        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.duplicate").value(false));

        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DUPLICATE"))
            .andExpect(jsonPath("$.duplicate").value(true));

        assertThat(eventRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("3. Invalid event payloads are rejected with meaningful errors")
    void invalidEventPayloadRejected() throws Exception {
        // Missing temperature on TEMPERATURE event
        Map<String, Object> missingTemp = Map.of(
            "eventId", "evt-bad-1",
            "deviceId", "DEV-T01",
            "eventType", "TEMPERATURE",
            "eventTimestamp", Instant.now().toString(),
            "payload", Map.of("note", "oops")
        );
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(missingTemp)))
            .andExpect(status().isBadRequest());

        // Out-of-range temperature
        Map<String, Object> badTemp = Map.of(
            "eventId", "evt-bad-2",
            "deviceId", "DEV-T01",
            "eventType", "TEMPERATURE",
            "eventTimestamp", Instant.now().toString(),
            "payload", Map.of("temperature", 9999.0)
        );
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(badTemp)))
            .andExpect(status().isBadRequest());

        // Unknown device
        Map<String, Object> unknownDev = Map.of(
            "eventId", "evt-bad-3",
            "deviceId", "DEV-NOPE",
            "eventType", "HEARTBEAT",
            "eventTimestamp", Instant.now().toString(),
            "payload", Map.of("status", "ONLINE")
        );
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(unknownDev)))
            .andExpect(status().isNotFound());

        // Timestamp too far in the future
        Map<String, Object> futureEvt = Map.of(
            "eventId", "evt-bad-4",
            "deviceId", "DEV-T01",
            "eventType", "HEARTBEAT",
            "eventTimestamp", Instant.now().plusSeconds(3600).toString(),
            "payload", Map.of("status", "ONLINE")
        );
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(futureEvt)))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("4. Device goes offline and triggers OFFLINE_DURATION incident")
    void deviceOfflineDetectionAndIncident() {
        device.setStatus(DeviceStatus.ONLINE);
        device.setLastSeen(Instant.now().minusSeconds(400)); // 6.6 min ago
        deviceRepository.save(device);

        int transitioned = healthMonitor.checkDeviceHealth(Instant.now());
        assertThat(transitioned).isEqualTo(1);

        Device after = deviceRepository.findByDeviceId("DEV-T01").orElseThrow();
        assertThat(after.getStatus()).isEqualTo(DeviceStatus.OFFLINE);

        List<Incident> incidents = incidentRepository.findAll();
        assertThat(incidents).hasSize(1);
        assertThat(incidents.get(0).getIncidentType()).isEqualTo("DEVICE_OFFLINE");
        assertThat(incidents.get(0).getStatus()).isEqualTo(IncidentStatus.OPEN);
    }

    @Test
    @DisplayName("5. Reconnected device replays buffered delayed & out-of-order events safely")
    void replayBufferedDelayedAndOutOfOrderEvents() throws Exception {
        Instant now = Instant.now();

        // First deliver current live reading (60°C)
        Map<String, Object> liveEvent = Map.of(
            "eventId", "evt-live-now",
            "deviceId", "DEV-T01",
            "eventType", "TEMPERATURE",
            "eventTimestamp", now.toString(),
            "payload", Map.of("temperature", 60.0)
        );
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(liveEvent)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.delayed").value(false))
            .andExpect(jsonPath("$.outOfOrder").value(false));

        // Now replay buffered older event recorded 2 minutes ago (48°C)
        Map<String, Object> buffered = Map.of(
            "eventId", "evt-buffered-old",
            "deviceId", "DEV-T01",
            "eventType", "TEMPERATURE",
            "eventTimestamp", now.minusSeconds(120).toString(),
            "payload", Map.of("temperature", 48.0, "buffered", true)
        );
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buffered)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.delayed").value(true))
            .andExpect(jsonPath("$.outOfOrder").value(true));

        // Live device snapshot must remain at 60°C (NOT overwritten by stale 48°C event!)
        Device current = deviceRepository.findByDeviceId("DEV-T01").orElseThrow();
        assertThat(current.getCurrentTemperature()).isEqualTo(60.0);
        assertThat(eventRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("6 & 7. Abnormal temperature triggers incident and repeated spikes deduplicate")
    void abnormalTempAndIncidentDeduplication() throws Exception {
        for (int i = 1; i <= 3; i++) {
            Map<String, Object> spike = Map.of(
                "eventId", "evt-spike-" + i,
                "deviceId", "DEV-T01",
                "eventType", "TEMPERATURE",
                "eventTimestamp", Instant.now().plusMillis(i).toString(),
                "payload", Map.of("temperature", 84.0 + i)
            );
            mockMvc.perform(post("/api/events")
                    .header("X-Device-API-Key", API_KEY)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(spike)))
                .andExpect(status().isCreated());
        }

        List<Incident> incidents = incidentRepository.findAll();
        assertThat(incidents).hasSize(1);
        assertThat(incidents.get(0).getIncidentType()).isEqualTo("HIGH_TEMPERATURE");
        assertThat(incidents.get(0).getOccurrenceCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("8. Incident acknowledge and resolve workflow (and new spike after resolve opens new incident)")
    void incidentAcknowledgeAndResolveWorkflow() throws Exception {
        Map<String, Object> spike = Map.of(
            "eventId", "evt-wf-1",
            "deviceId", "DEV-T01",
            "eventType", "ERROR",
            "eventTimestamp", Instant.now().toString(),
            "payload", Map.of("errorCode", "E-502", "message", "Coolant pump jam")
        );
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(spike)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.incidentsTriggered").value(1));

        Long incidentId = incidentRepository.findAll().get(0).getId();

        // Acknowledge
        mockMvc.perform(post("/api/incidents/" + incidentId + "/acknowledge")
                .header("Authorization", "Bearer " + jwtToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("notes", "Dispatching tech team"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
            .andExpect(jsonPath("$.acknowledgedBy").value("testadmin"));

        // Duplicate acknowledge rejected with 409
        mockMvc.perform(post("/api/incidents/" + incidentId + "/acknowledge")
                .header("Authorization", "Bearer " + jwtToken))
            .andExpect(status().isConflict());

        // Resolve
        mockMvc.perform(post("/api/incidents/" + incidentId + "/resolve")
                .header("Authorization", "Bearer " + jwtToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("notes", "Pump replaced and tested"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("RESOLVED"))
            .andExpect(jsonPath("$.resolvedBy").value("testadmin"));

        // Another error after resolution should create a brand new incident
        Map<String, Object> secondError = Map.of(
            "eventId", "evt-wf-2",
            "deviceId", "DEV-T01",
            "eventType", "ERROR",
            "eventTimestamp", Instant.now().plusMillis(10).toString(),
            "payload", Map.of("errorCode", "E-503", "message", "Pressure sensor fault")
        );
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(secondError)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.incidentsTriggered").value(1));

        assertThat(incidentRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("9. Backend health check returns UP with database connectivity")
    void backendHealthCheck() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/health"))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(node.get("status").asText()).isEqualTo("UP");
        assertThat(node.get("database").asText()).isEqualTo("UP");
        assertThat(node.get("registeredDevices").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("Protected APIs reject unauthenticated requests")
    void unauthorizedAccessRejected() throws Exception {
        mockMvc.perform(get("/api/devices"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10. External notification outage isolates incident creation and recovers on retry")
    void notificationOutageAndRetry() throws Exception {
        mockMvc.perform(post("/api/notifications/simulate-outage")
                .header("Authorization", "Bearer " + jwtToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("enabled", true))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.simulateOutage").value(true));

        Map<String, Object> spike = Map.of(
            "eventId", "evt-notif-1",
            "deviceId", "DEV-T01",
            "eventType", "TEMPERATURE",
            "eventTimestamp", Instant.now().toString(),
            "payload", Map.of("temperature", 91.0)
        );
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(spike)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.incidentsTriggered").value(1));

        assertThat(incidentRepository.count()).isEqualTo(1);
        assertThat(notificationRepository.countByStatus("FAILED")).isEqualTo(1);

        // Restore notification service and retry failed deliveries
        mockMvc.perform(post("/api/notifications/simulate-outage")
                .header("Authorization", "Bearer " + jwtToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("enabled", false))))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/notifications/retry-failed")
                .header("Authorization", "Bearer " + jwtToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.succeeded").value(1));

        assertThat(notificationRepository.countByStatus("DELIVERED")).isEqualTo(1);
        assertThat(notificationRepository.countByStatus("FAILED")).isEqualTo(0);
    }

    @Test
    @DisplayName("11. Rule evaluation audit log records why incidents were or were not created")
    void ruleEvaluationAuditLog() throws Exception {
        // Normal temperature -> NOT_MATCHED
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "eventId", "evt-eval-1",
                    "deviceId", "DEV-T01",
                    "eventType", "TEMPERATURE",
                    "eventTimestamp", Instant.now().toString(),
                    "payload", Map.of("temperature", 55.0)
                ))))
            .andExpect(status().isCreated());

        // High temperature -> INCIDENT_CREATED
        mockMvc.perform(post("/api/events")
                .header("X-Device-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "eventId", "evt-eval-2",
                    "deviceId", "DEV-T01",
                    "eventType", "TEMPERATURE",
                    "eventTimestamp", Instant.now().plusMillis(5).toString(),
                    "payload", Map.of("temperature", 89.0)
                ))))
            .andExpect(status().isCreated());

        mockMvc.perform(get("/api/rules/evaluations")
                .header("Authorization", "Bearer " + jwtToken)
                .param("deviceId", "DEV-T01"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].outcome").value("INCIDENT_CREATED"))
            .andExpect(jsonPath("$[1].outcome").value("NOT_MATCHED"));
    }

    @Test
    @DisplayName("12. Offline lifecycle: no 15s occurrence spam & no reopen after resolve until online")
    void offlineLifecycleNoSpamOrPrematureReopen() throws Exception {
        device.setStatus(DeviceStatus.ONLINE);
        device.setLastSeen(Instant.now().minusSeconds(400));
        deviceRepository.save(device);

        // First health check: marks offline and creates 1 incident
        healthMonitor.checkDeviceHealth(Instant.now());
        // Second health check 15s later: must NOT spam occurrenceCount
        healthMonitor.checkDeviceHealth(Instant.now().plusSeconds(15));

        List<Incident> incidents = incidentRepository.findAll();
        assertThat(incidents).hasSize(1);
        assertThat(incidents.get(0).getOccurrenceCount()).isEqualTo(1);

        // Resolve while still offline -> next health check must NOT reopen
        mockMvc.perform(post("/api/incidents/" + incidents.get(0).getId() + "/resolve")
                .header("Authorization", "Bearer " + jwtToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("notes", "Acknowledged maintenance"))))
            .andExpect(status().isOk());

        healthMonitor.checkDeviceHealth(Instant.now().plusSeconds(30));
        assertThat(incidentRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("13. 10-thread concurrent duplicate event delivery stores exactly 1 event")
    void concurrentDuplicateEventSuppression() throws Exception {
        String payload = objectMapper.writeValueAsString(Map.of(
            "eventId", "evt-concurrent-1",
            "deviceId", "DEV-T01",
            "eventType", "TEMPERATURE",
            "eventTimestamp", Instant.now().toString(),
            "payload", Map.of("temperature", 61.5)
        ));

        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch ready = new CountDownLatch(10);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < 10; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/events")
                        .header("X-Device-API-Key", API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                    .andReturn()
                    .getResponse()
                    .getStatus();
            }));
        }

        ready.await(5, TimeUnit.SECONDS);
        start.countDown();

        int createdCount = 0;
        int okCount = 0;
        for (Future<Integer> f : futures) {
            int code = f.get(10, TimeUnit.SECONDS);
            if (code == 201) createdCount++;
            else if (code == 200) okCount++;
        }
        pool.shutdown();

        assertThat(createdCount).isEqualTo(1);
        assertThat(okCount).isEqualTo(9);
        assertThat(eventRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("14. Incident linked events history & device/rule delete cascade cleanly")
    void incidentLinkedEventsAndCleanDelete() throws Exception {
        for (int i = 1; i <= 3; i++) {
            mockMvc.perform(post("/api/events")
                    .header("X-Device-API-Key", API_KEY)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of(
                        "eventId", "evt-link-" + i,
                        "deviceId", "DEV-T01",
                        "eventType", "TEMPERATURE",
                        "eventTimestamp", Instant.now().plusMillis(i).toString(),
                        "payload", Map.of("temperature", 85.0 + i)
                    ))))
                .andExpect(status().isCreated());
        }

        Long incidentId = incidentRepository.findAll().get(0).getId();
        mockMvc.perform(get("/api/incidents/" + incidentId + "/events")
                .header("Authorization", "Bearer " + jwtToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3));

        // Delete rule with existing incident -> 204 No Content (no 500 FK error)
        mockMvc.perform(delete("/api/rules/" + tempRule.getId())
                .header("Authorization", "Bearer " + jwtToken))
            .andExpect(status().isNoContent());

        // Delete device with existing events/incidents -> 204 No Content (no 500 FK error)
        mockMvc.perform(delete("/api/devices/DEV-T01")
                .header("Authorization", "Bearer " + jwtToken))
            .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("15. RBAC enforces ADMIN for device/rule writes and allows OPERATOR for incident actions")
    void rbacEnforcement() throws Exception {
        User op = new User();
        op.setUsername("testop");
        op.setEmail("testop@deviceops.io");
        op.setFullName("Test Operator");
        op.setPasswordHash(authService.encodePassword("secret123"));
        op.setRole(UserRole.OPERATOR);
        op.setActive(true);
        userRepository.save(op);

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "username", "testop",
                    "password", "secret123"
                ))))
            .andExpect(status().isOk())
            .andReturn();
        String opToken = objectMapper.readTree(loginResult.getResponse().getContentAsString()).get("token").asText();

        mockMvc.perform(delete("/api/devices/DEV-T01")
                .header("Authorization", "Bearer " + opToken))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/rules")
                .header("Authorization", "Bearer " + opToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "name", "Op Rule",
                    "ruleType", "TEMPERATURE_THRESHOLD",
                    "operator", "GT",
                    "thresholdValue", 75.0,
                    "severity", "MEDIUM",
                    "enabled", true
                ))))
            .andExpect(status().isForbidden());
    }
}
