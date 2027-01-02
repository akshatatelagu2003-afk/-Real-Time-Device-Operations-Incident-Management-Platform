package com.deviceops.repository;

import com.deviceops.model.entity.IncidentEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface IncidentEventRepository extends JpaRepository<IncidentEvent, Long> {
    boolean existsByIncidentIdAndEventId(Long incidentId, String eventId);
    List<IncidentEvent> findByIncidentIdOrderByLinkedAtDesc(Long incidentId);
    void deleteByIncidentIdIn(List<Long> incidentIds);
}
