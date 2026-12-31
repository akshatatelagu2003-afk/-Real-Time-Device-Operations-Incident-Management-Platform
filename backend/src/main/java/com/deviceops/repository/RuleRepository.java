package com.deviceops.repository;

import com.deviceops.model.entity.Rule;
import com.deviceops.model.enums.RuleType;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface RuleRepository extends JpaRepository<Rule, Long> {
    List<Rule> findAllByOrderByIdAsc();
    List<Rule> findByEnabledTrueAndRuleType(RuleType ruleType);
    long countByEnabledTrue();
}
