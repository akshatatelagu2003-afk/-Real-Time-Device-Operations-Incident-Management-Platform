package com.deviceops.repository;

import com.deviceops.model.entity.Incident;
import com.deviceops.model.enums.IncidentStatus;
import com.deviceops.model.enums.Severity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface IncidentRepository extends JpaRepository<Incident, Long> {
    Optional<Incident> findByActiveDedupKey(String activeDedupKey);
    Optional<Incident> findByIncidentCode(String incidentCode);

    @EntityGraph(attributePaths = {"device", "rule"})
    @Query("""
        SELECT i FROM Incident i
        WHERE (:status IS NULL OR i.status = :status)
          AND (:severity IS NULL OR i.severity = :severity)
          AND (:deviceId IS NULL OR i.deviceId = :deviceId)
        ORDER BY i.lastTriggeredAt DESC, i.id DESC
        """)
    List<Incident> findFiltered(
        @Param("status") IncidentStatus status,
        @Param("severity") Severity severity,
        @Param("deviceId") String deviceId,
        Pageable pageable
    );

    long countByStatus(IncidentStatus status);
    long countByStatusIn(Collection<IncidentStatus> statuses);
    long countBySeverityAndStatusIn(Severity severity, Collection<IncidentStatus> statuses);
    List<Incident> findByDeviceId(String deviceId);
    List<Incident> findByRuleId(Long ruleId);
    void deleteByDeviceId(String deviceId);
}
