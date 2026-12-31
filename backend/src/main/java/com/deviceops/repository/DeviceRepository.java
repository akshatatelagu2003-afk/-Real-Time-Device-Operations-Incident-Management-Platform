package com.deviceops.repository;

import com.deviceops.model.entity.Device;
import com.deviceops.model.enums.DeviceStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface DeviceRepository extends JpaRepository<Device, Long> {
    Optional<Device> findByDeviceId(String deviceId);
    boolean existsByDeviceId(String deviceId);
    List<Device> findAllByOrderByDeviceIdAsc();
    long countByStatus(DeviceStatus status);
}
