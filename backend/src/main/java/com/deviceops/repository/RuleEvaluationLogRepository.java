package com.deviceops.repository;

import com.deviceops.model.entity.RuleEvaluationLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RuleEvaluationLogRepository extends JpaRepository<RuleEvaluationLog, Long> {
    List<RuleEvaluationLog> findByEventIdOrderByEvaluatedAtDesc(String eventId);
    List<RuleEvaluationLog> findByDeviceIdOrderByEvaluatedAtDesc(String deviceId, Pageable pageable);
    List<RuleEvaluationLog> findByOrderByEvaluatedAtDesc(Pageable pageable);
}
