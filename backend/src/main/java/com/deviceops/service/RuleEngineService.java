package com.deviceops.service;

import com.deviceops.dto.IncidentDTOs;
import com.deviceops.model.entity.Device;
import com.deviceops.model.entity.DeviceEvent;
import com.deviceops.model.entity.Incident;
import com.deviceops.model.entity.Rule;
import com.deviceops.model.enums.EventType;
import com.deviceops.model.enums.IncidentStatus;
import com.deviceops.model.enums.RuleOperator;
import com.deviceops.model.enums.RuleType;
import com.deviceops.repository.IncidentRepository;
import com.deviceops.repository.RuleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    private final LiveUpdatePublisher publisher;

    public RuleEngineService(
        RuleRepository ruleRepository,
        IncidentRepository incidentRepository,
        LiveUpdatePublisher publisher
    ) {
        this.ruleRepository = ruleRepository;
        this.incidentRepository = incidentRepository;
        this.publisher = publisher;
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
                if (rule.getThresholdValue() != null
                    && compareNumeric(event.getTemperature(), rule.getThresholdValue(), rule.getOperator())) {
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
                    if (createOrUpdateIncident(device, rule, event.getEventId(), "HIGH_TEMPERATURE", title, desc, triggerValue)) {
                        newlyCreated++;
                    }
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
                    if (createOrUpdateIncident(device, rule, event.getEventId(), "DEVICE_ERROR", title, desc, errorMsg)) {
                        newlyCreated++;
                    }
                }
            }
        }

        return newlyCreated;
    }

    /**
     * Evaluates enabled OFFLINE_DURATION rules for a device currently marked OFFLINE.
     */
    @Transactional
    public int evaluateOfflineDevice(Device device, Instant now) {
        if (device.getOfflineSince() == null) {
            return 0;
        }
        long offlineSeconds = Duration.between(device.getOfflineSince(), now).getSeconds();
        double offlineMinutes = offlineSeconds / 60.0;
        int newlyCreated = 0;

        List<Rule> offlineRules = ruleRepository.findByEnabledTrueAndRuleType(RuleType.OFFLINE_DURATION);
        for (Rule rule : offlineRules) {
            double thresholdMinutes = rule.getThresholdValue() != null ? rule.getThresholdValue() : 5.0;
            if (offlineMinutes >= thresholdMinutes) {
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
        String triggerEventId,
        String incidentType,
        String title,
        String description,
        String triggerValue
    ) {
        String dedupKey = device.getDeviceId() + ":" + rule.getId();
        Optional<Incident> existingOpt = incidentRepository.findByActiveDedupKey(dedupKey);

        if (existingOpt.isPresent()) {
            Incident existing = existingOpt.get();
            existing.setOccurrenceCount(existing.getOccurrenceCount() + 1);
            existing.setLastTriggeredAt(Instant.now());
            existing.setLastTriggerValue(truncate(triggerValue, 120));
            if (triggerEventId != null) {
                existing.setTriggerEventId(triggerEventId);
            }
            existing.setDescription(truncate(description, 600));
            incidentRepository.save(existing);

            IncidentDTOs.IncidentResponse response = IncidentService.toResponse(existing);
            log.info("Deduplicated incident {} (occurrences={}) for key={}",
                existing.getIncidentCode(), existing.getOccurrenceCount(), dedupKey);
            publisher.publish("INCIDENT_UPDATED", response);
            return false;
        }

        Incident incident = new Incident();
        incident.setIncidentCode("INC-" + CODE_FMT.format(Instant.now()) + "-" +
            UUID.randomUUID().toString().substring(0, 4).toUpperCase());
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
            incident = incidentRepository.saveAndFlush(incident);
            IncidentDTOs.IncidentResponse response = IncidentService.toResponse(incident);
            log.warn("NEW INCIDENT [{}] {} severity={} device={}",
                incident.getIncidentCode(), incident.getIncidentType(), incident.getSeverity(), device.getDeviceId());
            publisher.publish("INCIDENT_CREATED", response);
            return true;
        } catch (DataIntegrityViolationException e) {
            // Concurrent race condition hit UNIQUE(active_dedup_key); safely update existing row
            log.debug("Concurrent incident creation race for key={}, retrying update", dedupKey);
            incidentRepository.findByActiveDedupKey(dedupKey).ifPresent(existing -> {
                existing.setOccurrenceCount(existing.getOccurrenceCount() + 1);
                existing.setLastTriggeredAt(Instant.now());
                existing.setLastTriggerValue(truncate(triggerValue, 120));
                incidentRepository.save(existing);
                publisher.publish("INCIDENT_UPDATED", IncidentService.toResponse(existing));
            });
            return false;
        }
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
