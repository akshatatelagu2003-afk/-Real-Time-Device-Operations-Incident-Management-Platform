package com.deviceops.service;

import com.deviceops.model.entity.Device;
import com.deviceops.model.enums.DeviceStatus;
import com.deviceops.repository.DeviceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class DeviceHealthMonitor {

    private static final Logger log = LoggerFactory.getLogger(DeviceHealthMonitor.class);

    private final DeviceRepository deviceRepository;
    private final RuleEngineService ruleEngineService;
    private final LiveUpdatePublisher publisher;
    private final long offlineThresholdSeconds;
    private final boolean enabled;

    public DeviceHealthMonitor(
        DeviceRepository deviceRepository,
        RuleEngineService ruleEngineService,
        LiveUpdatePublisher publisher,
        @Value("${app.device.offline-threshold-seconds:90}") long offlineThresholdSeconds,
        @Value("${app.device.health-check-enabled:true}") boolean enabled
    ) {
        this.deviceRepository = deviceRepository;
        this.ruleEngineService = ruleEngineService;
        this.publisher = publisher;
        this.offlineThresholdSeconds = offlineThresholdSeconds;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${app.device.health-check-interval-ms:15000}", initialDelay = 10000)
    @Transactional
    public void scheduledCheck() {
        if (!enabled) return;
        checkDeviceHealth(Instant.now());
    }

    @Transactional
    public int checkDeviceHealth(Instant now) {
        List<Device> devices = deviceRepository.findAll();
        int transitionedOffline = 0;

        for (Device device : devices) {
            if (device.getStatus() != DeviceStatus.OFFLINE) {
                Instant lastSeen = device.getLastSeen();
                if (lastSeen == null || Duration.between(lastSeen, now).getSeconds() >= offlineThresholdSeconds) {
                    device.setStatus(DeviceStatus.OFFLINE);
                    device.setOfflineSince(lastSeen != null ? lastSeen : now);
                    deviceRepository.save(device);
                    transitionedOffline++;
                    log.warn("Device {} transitioned to OFFLINE (lastSeen={})", device.getDeviceId(), lastSeen);
                    publisher.publish("DEVICE_UPDATED", DeviceService.toResponse(device));
                }
            }

            if (device.getStatus() == DeviceStatus.OFFLINE && device.getOfflineSince() != null) {
                ruleEngineService.evaluateOfflineDevice(device, now);
            }
        }
        return transitionedOffline;
    }
}
