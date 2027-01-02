package com.deviceops.controller;

import com.deviceops.dto.RuleDTOs;
import com.deviceops.model.entity.RuleEvaluationLog;
import com.deviceops.service.RuleEngineService;
import com.deviceops.service.RuleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/rules")
public class RuleController {

    private final RuleService ruleService;
    private final RuleEngineService ruleEngineService;

    public RuleController(RuleService ruleService, RuleEngineService ruleEngineService) {
        this.ruleService = ruleService;
        this.ruleEngineService = ruleEngineService;
    }

    @GetMapping("/evaluations")
    public ResponseEntity<List<RuleEvaluationLog>> listEvaluations(
        @RequestParam(required = false) String deviceId,
        @RequestParam(required = false) String eventId,
        @RequestParam(defaultValue = "50") int limit
    ) {
        return ResponseEntity.ok(ruleEngineService.listEvaluationLogs(deviceId, eventId, limit));
    }

    @GetMapping
    public ResponseEntity<List<RuleDTOs.RuleResponse>> listRules() {
        return ResponseEntity.ok(ruleService.listRules());
    }

    @GetMapping("/{id}")
    public ResponseEntity<RuleDTOs.RuleResponse> getRule(@PathVariable Long id) {
        return ResponseEntity.ok(ruleService.getRule(id));
    }

    @PostMapping
    public ResponseEntity<RuleDTOs.RuleResponse> createRule(@Valid @RequestBody RuleDTOs.SaveRuleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ruleService.createRule(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<RuleDTOs.RuleResponse> updateRule(
        @PathVariable Long id,
        @Valid @RequestBody RuleDTOs.SaveRuleRequest request
    ) {
        return ResponseEntity.ok(ruleService.updateRule(id, request));
    }

    @PatchMapping("/{id}/toggle")
    public ResponseEntity<RuleDTOs.RuleResponse> toggleRule(
        @PathVariable Long id,
        @Valid @RequestBody RuleDTOs.ToggleRuleRequest request
    ) {
        return ResponseEntity.ok(ruleService.toggleRule(id, request.enabled()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteRule(@PathVariable Long id) {
        ruleService.deleteRule(id);
        return ResponseEntity.noContent().build();
    }
}
