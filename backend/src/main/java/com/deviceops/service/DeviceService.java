package com.deviceops.service;

import com.deviceops.dto.DeviceDTOs;
import com.deviceops.exception.ApiException;
import com.deviceops.model.entity.Device;
import com.deviceops.model.entity.Incident;
import com.deviceops.model.enums.DeviceStatus;
import com.deviceops.repository.DeviceEventRepository;
import com.deviceops.repository.DeviceRepository;
import com.deviceops.repository.IncidentEventRepository;
import com.deviceops.repository.IncidentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
public class DeviceService {

    private static final Logger log = LoggerFactory.getLogger(DeviceService.class);

    private final DeviceRepository deviceRepository;
    private final DeviceEventRepository eventRepository;
    private final IncidentRepository incidentRepository;
    private final IncidentEventRepository incidentEventRepository;
    private final LiveUpdatePublisher publisher;

    public DeviceService(
        DeviceRepository deviceRepository,
        DeviceEventRepository eventRepository,
        IncidentRepository incidentRepository,
        IncidentEventRepository incidentEventRepository,
        LiveUpdatePublisher publisher
    ) {
        this.deviceRepository = deviceRepository;
        this.eventRepository = eventRepository;
        this.incidentRepository = incidentRepository;
        this.incidentEventRepository = incidentEventRepository;
        this.publisher = publisher;
    }

    @Transactional(readOnly = true)
    public List<DeviceDTOs.DeviceResponse> listDevices() {
        return deviceRepository.findAllByOrderByDeviceIdAsc().stream()
            .map(DeviceService::toResponse)
            .toList();
    }

    @Transactional(readOnly = true)
    public DeviceDTOs.DeviceResponse getDevice(String deviceId) {
        return toResponse(findByDeviceId(deviceId));
    }

    @Transactional
    public DeviceDTOs.DeviceResponse createDevice(DeviceDTOs.CreateDeviceRequest request) {
        String normalizedId = request.deviceId().trim().toUpperCase();
        if (deviceRepository.existsByDeviceId(normalizedId)) {
            throw ApiException.conflict("Device with ID '" + normalizedId + "' already exists");
        }

        Device device = new Device();
        device.setDeviceId(normalizedId);
        device.setDeviceName(request.deviceName().trim());
        device.setLocation(request.location().trim());
        device.setDeviceType(
            request.deviceType() != null && !request.deviceType().isBlank()
                ? request.deviceType().trim()
                : "Industrial Sensor"
        );
        device.setFirmwareVersion(
            request.firmwareVersion() != null && !request.firmwareVersion().isBlank()
                ? request.firmwareVersion().trim()
                : "v1.0.0"
        );
        device.setStatus(DeviceStatus.OFFLINE);
        device.setOfflineSince(Instant.now());

        device = deviceRepository.save(device);
        DeviceDTOs.DeviceResponse response = toResponse(device);
        log.info("Registered device {} ({})", device.getDeviceId(), device.getLocation());
        publisher.publish("DEVICE_UPDATED", response);
        return response;
    }

    @Transactional
    public DeviceDTOs.DeviceResponse updateDevice(String deviceId, DeviceDTOs.UpdateDeviceRequest request) {
        Device device = findByDeviceId(deviceId);
        device.setDeviceName(request.deviceName().trim());
        device.setLocation(request.location().trim());
        if (request.deviceType() != null && !request.deviceType().isBlank()) {
            device.setDeviceType(request.deviceType().trim());
        }
        if (request.firmwareVersion() != null && !request.firmwareVersion().isBlank()) {
            device.setFirmwareVersion(request.firmwareVersion().trim());
        }
        if (request.status() != null) {
            device.setStatus(request.status());
            if (request.status() == DeviceStatus.OFFLINE) {
                if (device.getOfflineSince() == null) device.setOfflineSince(Instant.now());
            } else {
                device.setOfflineSince(null);
            }
        }

        device = deviceRepository.save(device);
        DeviceDTOs.DeviceResponse response = toResponse(device);
        log.info("Updated device {}", device.getDeviceId());
        publisher.publish("DEVICE_UPDATED", response);
        return response;
    }

    @Transactional
    public void deleteDevice(String deviceId) {
        Device device = findByDeviceId(deviceId);
        List<Incident> incidents = incidentRepository.findByDeviceId(device.getDeviceId());
        if (!incidents.isEmpty()) {
            List<Long> incidentIds = incidents.stream().map(Incident::getId).toList();
            incidentEventRepository.deleteByIncidentIdIn(incidentIds);
            incidentRepository.deleteByDeviceId(device.getDeviceId());
        }
        eventRepository.deleteByDeviceId(device.getDeviceId());
        deviceRepository.delete(device);
        log.info("Deleted device {} and associated telemetry/incidents", device.getDeviceId());
        publisher.publish("DEVICE_DELETED", device.getDeviceId());
    }

    public Device findByDeviceId(String deviceId) {
        String normalized = deviceId.trim().toUpperCase(Locale.ROOT);
        return deviceRepository.findByDeviceId(normalized)
            .orElseThrow(() -> ApiException.notFound("Device '" + deviceId + "' not found"));
    }

    public static DeviceDTOs.DeviceResponse toResponse(Device d) {
        return new DeviceDTOs.DeviceResponse(
            d.getId(),
            d.getDeviceId(),
            d.getDeviceName(),
            d.getLocation(),
            d.getDeviceType(),
            d.getStatus(),
            d.getCurrentTemperature(),
            d.getFirmwareVersion(),
            d.getLastSeen(),
            d.getLastEventTimestamp(),
            d.getOfflineSince(),
            d.getCreatedAt(),
            d.getUpdatedAt()
        );
    }
}
