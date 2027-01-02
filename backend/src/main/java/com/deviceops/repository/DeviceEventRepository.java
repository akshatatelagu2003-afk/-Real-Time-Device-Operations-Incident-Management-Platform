package com.deviceops.repository;

import com.deviceops.model.entity.DeviceEvent;
import com.deviceops.model.enums.EventType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface DeviceEventRepository extends JpaRepository<DeviceEvent, Long> {
    boolean existsByEventId(String eventId);
    java.util.Optional<DeviceEvent> findByEventId(String eventId);

    @Query("""
        SELECT e FROM DeviceEvent e
        WHERE (:deviceId IS NULL OR e.deviceId = :deviceId)
          AND (:eventType IS NULL OR e.eventType = :eventType)
        ORDER BY e.receivedAt DESC, e.id DESC
        """)
    List<DeviceEvent> findRecentFiltered(
        @Param("deviceId") String deviceId,
        @Param("eventType") EventType eventType,
        Pageable pageable
    );

    List<DeviceEvent> findByDeviceIdOrderByEventTimestampDesc(String deviceId, Pageable pageable);
    void deleteByDeviceId(String deviceId);
    long countByEventType(EventType eventType);
    long countByDelayedTrue();
    long countByOutOfOrderTrue();
}
