package com.deviceops.service;

import com.deviceops.dto.IncidentDTOs;
import com.deviceops.model.entity.Device;
import com.deviceops.model.entity.DeviceEvent;
import com.deviceops.model.entity.Incident;
import com.deviceops.model.entity.IncidentEvent;
import com.deviceops.model.entity.Rule;
import com.deviceops.model.entity.RuleEvaluationLog;
import com.deviceops.model.enums.EventType;
import com.deviceops.model.enums.IncidentStatus;
import com.deviceops.model.enums.RuleOperator;
import com.deviceops.model.enums.RuleType;
import com.deviceops.repository.IncidentEventRepository;
import com.deviceops.repository.IncidentRepository;
import com.deviceops.repository.RuleEvaluationLogRepository;
import com.deviceops.repository.RuleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class RuleEngineService {

    private static final Logger log = LoggerFactory.getLogger(RuleEngineService.class);
    private static final DateTimeFormatter CODE_FMT =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final RuleRepository ruleRepository;
    private final IncidentRepository incidentRepository;
    private final IncidentEventRepository incidentEventRepository;
    private final RuleEvaluationLogRepository evaluationLogRepository;
    private final NotificationService notificationService;
    private final LiveUpdatePublisher publisher;
    private final TransactionTemplate requiresNewTx;

    public RuleEngineService(
        RuleRepository ruleRepository,
        IncidentRepository incidentRepository,
        IncidentEventRepository incidentEventRepository,
        RuleEvaluationLogRepository evaluationLogRepository,
        NotificationService notificationService,
        LiveUpdatePublisher publisher,
        PlatformTransactionManager transactionManager
    ) {
        this.ruleRepository = ruleRepository;
        this.incidentRepository = incidentRepository;
        this.incidentEventRepository = incidentEventRepository;
        this.evaluationLogRepository = evaluationLogRepository;
        this.notificationService = notificationService;
        this.publisher = publisher;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Evaluates all enabled event-based rules against an ingested event.
     * Returns the count of newly created incidents (duplicate active incidents are merged/updated).
     */
    @Transactional
    public int evaluateEvent(Device device, DeviceEvent event, Map<String, Object> payload) {
        int newlyCreated = 0;

        if (event.getTemperature() != null) {
            List<Rule> tempRules = ruleRepository.findByEnabledTrueAndRuleType(RuleType.TEMPERATURE_THRESHOLD);
            for (Rule rule : tempRules) {
                boolean matched = rule.getThresholdValue() != null
                    && compareNumeric(event.getTemperature(), rule.getThresholdValue(), rule.getOperator());
                if (matched) {
                    String triggerValue = String.format("%.1f°C", event.getTemperature());
                    String title = rule.getName() + " on " + device.getDeviceId();
                    String desc = String.format(
                        "Device %s (%s) reported temperature %.1f°C which violates threshold (%s %.1f°C).",
                        device.getDeviceName(),
                        device.getLocation(),
                        event.getTemperature(),
                        operatorSymbol(rule.getOperator()),
                        rule.getThresholdValue()
                    );
                    if (createOrUpdateIncident(device, rule, event, "HIGH_TEMPERATURE", title, desc, triggerValue)) {
                        newlyCreated++;
                    }
                } else {
                    recordEvaluation(
                        event.getEventId(),
                        device.getDeviceId(),
                        rule,
                        false,
                        "NOT_MATCHED",
                        String.format("Temperature %.1f°C did not satisfy %s %.1f°C",
                            event.getTemperature(), operatorSymbol(rule.getOperator()),
                            rule.getThresholdValue() != null ? rule.getThresholdValue() : 0.0)
                    );
                }
            }
        }

        if (event.getEventType() == EventType.ERROR) {
            List<Rule> errorRules = ruleRepository.findByEnabledTrueAndRuleType(RuleType.ERROR_EVENT);
            String errorMsg = extractErrorMessage(payload);
            for (Rule rule : errorRules) {
                if (matchesErrorFilter(rule.getConditionValue(), errorMsg)) {
                    String title = "Device Error on " + device.getDeviceId();
                    String desc = String.format(
                        "Device %s (%s) reported an ERROR event: %s",
                        device.getDeviceName(),
                        device.getLocation(),
                        errorMsg
                    );
                    if (createOrUpdateIncident(device, rule, event, "DEVICE_ERROR", title, desc, errorMsg)) {
                        newlyCreated++;
                    }
                } else {
                    recordEvaluation(
                        event.getEventId(),
                        device.getDeviceId(),
                        rule,
                        false,
                        "NOT_MATCHED",
                        "Error message '" + truncate(errorMsg, 120) + "' did not match filter '" + rule.getConditionValue() + "'"
                    );
                }
            }
        }

        List<Rule> typeRules = ruleRepository.findByEnabledTrueAndRuleType(RuleType.EVENT_TYPE);
        String payloadText = payload != null ? payload.toString() : "";
        for (Rule rule : typeRules) {
            if (matchesEventTypeRule(rule.getConditionValue(), event.getEventType(), payloadText)) {
                String title = rule.getName() + " on " + device.getDeviceId();
                String desc = String.format(
                    "Device %s (%s) reported %s event matching rule condition '%s'.",
                    device.getDeviceName(),
                    device.getLocation(),
                    event.getEventType(),
                    rule.getConditionValue() != null ? rule.getConditionValue() : event.getEventType().name()
                );
                if (createOrUpdateIncident(device, rule, event, "EVENT_TYPE_MATCH", title, desc, event.getEventType().name())) {
                    newlyCreated++;
                }
            } else {
                recordEvaluation(
                    event.getEventId(),
                    device.getDeviceId(),
                    rule,
                    false,
                    "NOT_MATCHED",
                    "Event type " + event.getEventType() + " did not match '" + rule.getConditionValue() + "'"
                );
            }
        }

        return newlyCreated;
    }

    /**
     * Evaluates enabled OFFLINE_DURATION rules for a device currently marked OFFLINE.
     * Enforces one incident per offline episode (no 15s occurrence spam or auto-reopen until device comes back online).
     */
    @Transactional
    public int evaluateOfflineDevice(Device device, Instant now) {
        if (device.getOfflineSince() == null || device.isOfflineIncidentRaised()) {
            return 0;
        }
        long offlineSeconds = Duration.between(device.getOfflineSince(), now).getSeconds();
        double offlineMinutes = offlineSeconds / 60.0;
        int newlyCreated = 0;

        List<Rule> offlineRules = ruleRepository.findByEnabledTrueAndRuleType(RuleType.OFFLINE_DURATION);
        for (Rule rule : offlineRules) {
            double thresholdMinutes = rule.getThresholdValue() != null ? rule.getThresholdValue() : 5.0;
            RuleOperator op = rule.getOperator() != null ? rule.getOperator() : RuleOperator.GTE;
            if (compareNumeric(offlineMinutes, thresholdMinutes, op)) {
                String triggerValue = String.format("%.1f min offline", offlineMinutes);
                String title = "Device Offline: " + device.getDeviceId();
                String desc = String.format(
                    "Device %s (%s) has been offline for %.1f minutes (threshold: %.1f minutes).",
                    device.getDeviceName(),
                    device.getLocation(),
                    offlineMinutes,
                    thresholdMinutes
                );
                if (createOrUpdateIncident(device, rule, null, "DEVICE_OFFLINE", title, desc, triggerValue)) {
                    newlyCreated++;
                    device.setOfflineIncidentRaised(true);
                }
            }
        }
        return newlyCreated;
    }

    /**
     * Deduplicates incidents per (device, rule) while OPEN or ACKNOWLEDGED.
     * Returns true if a brand-new incident was created, false if an existing active incident was updated.
     */
    private boolean createOrUpdateIncident(
        Device device,
        Rule rule,
        DeviceEvent triggerEvent,
        String incidentType,
        String title,
        String description,
        String triggerValue
    ) {
        String triggerEventId = triggerEvent != null ? triggerEvent.getEventId() : null;
        String dedupKey = device.getDeviceId() + ":" + rule.getId();
        Optional<Incident> existingOpt = incidentRepository.findByActiveDedupKey(dedupKey);

        if (existingOpt.isPresent()) {
            Incident existing = existingOpt.get();
            existing.setOccurrenceCount(existing.getOccurrenceCount() + 1);
            boolean isNewerOrLive = triggerEvent == null
                || triggerEvent.getEventTimestamp() == null
                || existing.getLastTriggeredAt() == null
                || !triggerEvent.getEventTimestamp().isBefore(existing.getLastTriggeredAt());
            if (isNewerOrLive) {
                existing.setLastTriggeredAt(Instant.now());
                existing.setLastTriggerValue(truncate(triggerValue, 120));
                if (triggerEventId != null) {
                    existing.setTriggerEventId(triggerEventId);
                }
                existing.setDescription(truncate(description, 600));
            }
            incidentRepository.save(existing);
            linkIncidentEvent(existing.getId(), triggerEvent, triggerValue);

            IncidentDTOs.IncidentResponse response = IncidentService.toResponse(existing);
            log.info("Deduplicated incident {} (occurrences={}) for key={}",
                existing.getIncidentCode(), existing.getOccurrenceCount(), dedupKey);
            recordEvaluation(
                triggerEventId,
                device.getDeviceId(),
                rule,
                true,
                "INCIDENT_DEDUPLICATED",
                "Matched rule (" + triggerValue + "); merged into active incident " + existing.getIncidentCode()
                    + " (occurrences=" + existing.getOccurrenceCount() + ")"
            );
            publisher.publish("INCIDENT_UPDATED", response);
            return false;
        }

        Incident incident = new Incident();
        incident.setIncidentCode("INC-" + CODE_FMT.format(Instant.now()) + "-" +
            UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        incident.setDevice(device);
        incident.setDeviceId(device.getDeviceId());
        incident.setRule(rule);
        incident.setTriggerEventId(triggerEventId);
        incident.setIncidentType(incidentType);
        incident.setTitle(truncate(title, 160));
        incident.setDescription(truncate(description, 600));
        incident.setSeverity(rule.getSeverity());
        incident.setStatus(IncidentStatus.OPEN);
        incident.setActiveDedupKey(dedupKey);
        incident.setOccurrenceCount(1);
        incident.setLastTriggerValue(truncate(triggerValue, 120));
        incident.setLastTriggeredAt(Instant.now());

        try {
            final Incident toSave = incident;
            incident = requiresNewTx.execute(status -> incidentRepository.saveAndFlush(toSave));
            linkIncidentEvent(incident.getId(), triggerEvent, triggerValue);
            IncidentDTOs.IncidentResponse response = IncidentService.toResponse(incident);
            log.warn("NEW INCIDENT [{}] {} severity={} device={}",
                incident.getIncidentCode(), incident.getIncidentType(), incident.getSeverity(), device.getDeviceId());
            recordEvaluation(
                triggerEventId,
                device.getDeviceId(),
                rule,
                true,
                "INCIDENT_CREATED",
                "Matched rule (" + triggerValue + "); created incident " + incident.getIncidentCode()
            );
            try {
                notificationService.notifyIncident(incident);
            } catch (Exception notifEx) {
                log.error("Notification dispatch failed for {}: {}", incident.getIncidentCode(), notifEx.getMessage());
            }
            publisher.publish("INCIDENT_CREATED", response);
            return true;
        } catch (DataIntegrityViolationException e) {
            log.debug("Concurrent incident creation race for key={}, updating existing row", dedupKey);
            incidentRepository.findByActiveDedupKey(dedupKey).ifPresent(existing -> {
                existing.setOccurrenceCount(existing.getOccurrenceCount() + 1);
                existing.setLastTriggeredAt(Instant.now());
                existing.setLastTriggerValue(truncate(triggerValue, 120));
                if (triggerEventId != null) {
                    existing.setTriggerEventId(triggerEventId);
                }
                incidentRepository.save(existing);
                linkIncidentEvent(existing.getId(), triggerEvent, triggerValue);
                publisher.publish("INCIDENT_UPDATED", IncidentService.toResponse(existing));
            });
            return false;
        }
    }

    private void linkIncidentEvent(Long incidentId, DeviceEvent triggerEvent, String triggerValue) {
        if (incidentId == null || triggerEvent == null || triggerEvent.getEventId() == null) {
            return;
        }
        if (incidentEventRepository.existsByIncidentIdAndEventId(incidentId, triggerEvent.getEventId())) {
            return;
        }
        IncidentEvent link = new IncidentEvent();
        link.setIncidentId(incidentId);
        link.setEventId(triggerEvent.getEventId());
        link.setEventType(triggerEvent.getEventType() != null ? triggerEvent.getEventType().name() : null);
        link.setEventTimestamp(triggerEvent.getEventTimestamp());
        link.setTriggerValue(truncate(triggerValue, 120));
        try {
            requiresNewTx.executeWithoutResult(status -> incidentEventRepository.saveAndFlush(link));
        } catch (DataIntegrityViolationException ignored) {
            // concurrent duplicate link ignored safely
        }
    }

    @Transactional(readOnly = true)
    public List<RuleEvaluationLog> listEvaluationLogs(String deviceId, String eventId, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        if (eventId != null && !eventId.isBlank()) {
            return evaluationLogRepository.findByEventIdOrderByEvaluatedAtDesc(eventId.trim());
        }
        if (deviceId != null && !deviceId.isBlank()) {
            return evaluationLogRepository.findByDeviceIdOrderByEvaluatedAtDesc(deviceId.trim(), PageRequest.of(0, safeLimit));
        }
        return evaluationLogRepository.findByOrderByEvaluatedAtDesc(PageRequest.of(0, safeLimit));
    }

    private void recordEvaluation(
        String eventId,
        String deviceId,
        Rule rule,
        boolean matched,
        String outcome,
        String reason
    ) {
        RuleEvaluationLog logEntry = new RuleEvaluationLog();
        logEntry.setEventId(eventId);
        logEntry.setDeviceId(deviceId);
        logEntry.setRuleId(rule.getId());
        logEntry.setRuleName(rule.getName());
        logEntry.setRuleType(rule.getRuleType().name());
        logEntry.setMatched(matched);
        logEntry.setOutcome(outcome);
        logEntry.setReason(truncate(reason, 500));
        evaluationLogRepository.save(logEntry);
    }

    private boolean compareNumeric(double actual, double threshold, RuleOperator operator) {
        if (operator == null) operator = RuleOperator.GT;
        return switch (operator) {
            case GT -> actual > threshold;
            case GTE -> actual >= threshold;
            case LT -> actual < threshold;
            case LTE -> actual <= threshold;
            case EQ -> Double.compare(actual, threshold) == 0;
        };
    }

    private String operatorSymbol(RuleOperator operator) {
        if (operator == null) return ">";
        return switch (operator) {
            case GT -> ">";
            case GTE -> ">=";
            case LT -> "<";
            case LTE -> "<=";
            case EQ -> "=";
        };
    }

    private boolean matchesEventTypeRule(String conditionValue, EventType actualType, String payloadText) {
        if (conditionValue == null || conditionValue.isBlank()) {
            return true;
        }
        String trimmed = conditionValue.trim();
        int colonIdx = trimmed.indexOf(':');
        if (colonIdx > 0) {
            String expectedType = trimmed.substring(0, colonIdx).trim();
            String keyword = trimmed.substring(colonIdx + 1).trim();
            return actualType.name().equalsIgnoreCase(expectedType)
                && (keyword.isEmpty() || payloadText.toLowerCase().contains(keyword.toLowerCase()));
        }
        return actualType.name().equalsIgnoreCase(trimmed);
    }

    private boolean matchesErrorFilter(String conditionValue, String errorMessage) {
        if (conditionValue == null || conditionValue.isBlank()) {
            return true;
        }
        return errorMessage.toLowerCase().contains(conditionValue.trim().toLowerCase());
    }

    private String extractErrorMessage(Map<String, Object> payload) {
        if (payload == null) return "Unspecified device error";
        Object msg = payload.get("message");
        Object code = payload.get("errorCode");
        if (code != null && msg != null) {
            return code + ": " + msg;
        }
        if (msg != null) return String.valueOf(msg);
        if (code != null) return "Error code " + code;
        return payload.toString();
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }
}
