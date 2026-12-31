package com.deviceops.dto;

import com.deviceops.model.enums.RuleOperator;
import com.deviceops.model.enums.RuleType;
import com.deviceops.model.enums.Severity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class RuleDTOs {
    private RuleDTOs() {}

    public record SaveRuleRequest(
        @NotBlank(message = "Rule name is required")
        @Size(max = 120)
        String name,

        @Size(max = 500)
        String description,

        @NotNull(message = "Rule type is required")
        RuleType ruleType,

        RuleOperator operator,
        Double thresholdValue,

        @Size(max = 120)
        String conditionValue,

        @NotNull(message = "Severity is required")
        Severity severity,

        Boolean enabled
    ) {}

    public record ToggleRuleRequest(
        @NotNull(message = "enabled flag is required")
        Boolean enabled
    ) {}

    public record RuleResponse(
        Long id,
        String name,
        String description,
        RuleType ruleType,
        RuleOperator operator,
        Double thresholdValue,
        String conditionValue,
        Severity severity,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt
    ) {}
}
