package com.deviceops.service;

import com.deviceops.dto.RuleDTOs;
import com.deviceops.exception.ApiException;
import com.deviceops.model.entity.Incident;
import com.deviceops.model.entity.Rule;
import com.deviceops.model.enums.RuleOperator;
import com.deviceops.model.enums.RuleType;
import com.deviceops.repository.IncidentRepository;
import com.deviceops.repository.RuleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class RuleService {

    private static final Logger log = LoggerFactory.getLogger(RuleService.class);

    private final RuleRepository ruleRepository;
    private final IncidentRepository incidentRepository;
    private final LiveUpdatePublisher publisher;

    public RuleService(
        RuleRepository ruleRepository,
        IncidentRepository incidentRepository,
        LiveUpdatePublisher publisher
    ) {
        this.ruleRepository = ruleRepository;
        this.incidentRepository = incidentRepository;
        this.publisher = publisher;
    }

    @Transactional(readOnly = true)
    public List<RuleDTOs.RuleResponse> listRules() {
        return ruleRepository.findAllByOrderByIdAsc().stream()
            .map(RuleService::toResponse)
            .toList();
    }

    @Transactional(readOnly = true)
    public RuleDTOs.RuleResponse getRule(Long id) {
        return toResponse(findById(id));
    }

    @Transactional
    public RuleDTOs.RuleResponse createRule(RuleDTOs.SaveRuleRequest request) {
        validateRule(request);
        Rule rule = new Rule();
        applyRequest(rule, request);
        rule.setEnabled(request.enabled() == null || request.enabled());
        rule = ruleRepository.save(rule);
        RuleDTOs.RuleResponse response = toResponse(rule);
        log.info("Created rule id={} name='{}' type={}", rule.getId(), rule.getName(), rule.getRuleType());
        publisher.publish("RULE_UPDATED", response);
        return response;
    }

    @Transactional
    public RuleDTOs.RuleResponse updateRule(Long id, RuleDTOs.SaveRuleRequest request) {
        validateRule(request);
        Rule rule = findById(id);
        applyRequest(rule, request);
        if (request.enabled() != null) {
            rule.setEnabled(request.enabled());
        }
        rule = ruleRepository.save(rule);
        RuleDTOs.RuleResponse response = toResponse(rule);
        log.info("Updated rule id={} name='{}' enabled={}", rule.getId(), rule.getName(), rule.isEnabled());
        publisher.publish("RULE_UPDATED", response);
        return response;
    }

    @Transactional
    public RuleDTOs.RuleResponse toggleRule(Long id, boolean enabled) {
        Rule rule = findById(id);
        rule.setEnabled(enabled);
        rule = ruleRepository.save(rule);
        RuleDTOs.RuleResponse response = toResponse(rule);
        log.info("Toggled rule id={} enabled={}", rule.getId(), enabled);
        publisher.publish("RULE_UPDATED", response);
        return response;
    }

    @Transactional
    public void deleteRule(Long id) {
        Rule rule = findById(id);
        List<Incident> linked = incidentRepository.findByRuleId(id);
        if (!linked.isEmpty()) {
            linked.forEach(inc -> inc.setRule(null));
            incidentRepository.saveAll(linked);
        }
        ruleRepository.delete(rule);
        log.info("Deleted rule id={} name='{}'", rule.getId(), rule.getName());
        publisher.publish("RULE_DELETED", id);
    }

    private void validateRule(RuleDTOs.SaveRuleRequest request) {
        if (request.ruleType() == RuleType.TEMPERATURE_THRESHOLD) {
            if (request.thresholdValue() == null) {
                throw ApiException.badRequest("thresholdValue is required for TEMPERATURE_THRESHOLD rules");
            }
            if (request.thresholdValue() < -100 || request.thresholdValue() > 500) {
                throw ApiException.badRequest("Temperature threshold must be between -100 and 500 °C");
            }
        } else if (request.ruleType() == RuleType.OFFLINE_DURATION) {
            if (request.thresholdValue() == null || request.thresholdValue() <= 0) {
                throw ApiException.badRequest("A positive thresholdValue (minutes) is required for OFFLINE_DURATION rules");
            }
        }
    }

    private void applyRequest(Rule rule, RuleDTOs.SaveRuleRequest request) {
        rule.setName(request.name().trim());
        rule.setDescription(request.description() != null ? request.description().trim() : "");
        rule.setRuleType(request.ruleType());
        rule.setOperator(request.operator() != null ? request.operator() : RuleOperator.GT);
        rule.setThresholdValue(request.thresholdValue());
        rule.setConditionValue(
            request.conditionValue() != null && !request.conditionValue().isBlank()
                ? request.conditionValue().trim()
                : null
        );
        rule.setSeverity(request.severity());
    }

    private Rule findById(Long id) {
        return ruleRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("Rule not found with id: " + id));
    }

    public static RuleDTOs.RuleResponse toResponse(Rule rule) {
        return new RuleDTOs.RuleResponse(
            rule.getId(),
            rule.getName(),
            rule.getDescription(),
            rule.getRuleType(),
            rule.getOperator(),
            rule.getThresholdValue(),
            rule.getConditionValue(),
            rule.getSeverity(),
            rule.isEnabled(),
            rule.getCreatedAt(),
            rule.getUpdatedAt()
        );
    }
}
