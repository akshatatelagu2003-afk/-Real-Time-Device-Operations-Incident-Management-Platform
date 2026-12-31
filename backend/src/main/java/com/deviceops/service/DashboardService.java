package com.deviceops.service;

import com.deviceops.dto.DashboardStatsDTO;
import com.deviceops.dto.DeviceDTOs;
import com.deviceops.dto.EventDTOs;
import com.deviceops.dto.IncidentDTOs;
import com.deviceops.model.enums.DeviceStatus;
import com.deviceops.model.enums.IncidentStatus;
import com.deviceops.model.enums.Severity;
import com.deviceops.repository.DeviceEventRepository;
import com.deviceops.repository.DeviceRepository;
import com.deviceops.repository.IncidentRepository;
import com.deviceops.repository.RuleRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class DashboardService {

    private static final EnumSet<IncidentStatus> ACTIVE_STATUSES =
        EnumSet.of(IncidentStatus.OPEN, IncidentStatus.ACKNOWLEDGED);

    private final DeviceRepository deviceRepository;
    private final DeviceEventRepository eventRepository;
    private final IncidentRepository incidentRepository;
    private final RuleRepository ruleRepository;

    public DashboardService(
        DeviceRepository deviceRepository,
        DeviceEventRepository eventRepository,
        IncidentRepository incidentRepository,
        RuleRepository ruleRepository
    ) {
        this.deviceRepository = deviceRepository;
        this.eventRepository = eventRepository;
        this.incidentRepository = incidentRepository;
        this.ruleRepository = ruleRepository;
    }

    @Transactional(readOnly = true)
    public DashboardStatsDTO getStats() {
        long totalDevices = deviceRepository.count();
        long onlineDevices = deviceRepository.countByStatus(DeviceStatus.ONLINE);
        long offlineDevices = deviceRepository.countByStatus(DeviceStatus.OFFLINE);
        long warningDevices = deviceRepository.countByStatus(DeviceStatus.WARNING);
        long errorDevices = deviceRepository.countByStatus(DeviceStatus.ERROR);

        long openIncidents = incidentRepository.countByStatus(IncidentStatus.OPEN);
        long acknowledgedIncidents = incidentRepository.countByStatus(IncidentStatus.ACKNOWLEDGED);
        long resolvedIncidents = incidentRepository.countByStatus(IncidentStatus.RESOLVED);
        long activeIncidents = openIncidents + acknowledgedIncidents;

        long totalEvents = eventRepository.count();
        long delayedEvents = eventRepository.countByDelayedTrue();
        long outOfOrderEvents = eventRepository.countByOutOfOrderTrue();
        long enabledRules = ruleRepository.countByEnabledTrue();

        Map<String, Long> activeBySeverity = new LinkedHashMap<>();
        for (Severity sev : Severity.values()) {
            activeBySeverity.put(sev.name(), incidentRepository.countBySeverityAndStatusIn(sev, ACTIVE_STATUSES));
        }

        Map<String, Long> deviceStatusCounts = new LinkedHashMap<>();
        deviceStatusCounts.put("ONLINE", onlineDevices);
        deviceStatusCounts.put("WARNING", warningDevices);
        deviceStatusCounts.put("ERROR", errorDevices);
        deviceStatusCounts.put("OFFLINE", offlineDevices);

        List<EventDTOs.EventResponse> recentEvents = eventRepository
            .findRecentFiltered(null, null, PageRequest.of(0, 8))
            .stream()
            .map(EventIngestionService::toResponse)
            .toList();

        List<IncidentDTOs.IncidentResponse> recentIncidents = incidentRepository
            .findFiltered(null, null, null, PageRequest.of(0, 6))
            .stream()
            .map(IncidentService::toResponse)
            .toList();

        List<DeviceDTOs.DeviceResponse> devices = deviceRepository.findAllByOrderByDeviceIdAsc()
            .stream()
            .map(DeviceService::toResponse)
            .toList();

        return new DashboardStatsDTO(
            totalDevices,
            onlineDevices,
            offlineDevices,
            warningDevices,
            errorDevices,
            activeIncidents,
            openIncidents,
            acknowledgedIncidents,
            resolvedIncidents,
            totalEvents,
            delayedEvents,
            outOfOrderEvents,
            enabledRules,
            activeBySeverity,
            deviceStatusCounts,
            recentEvents,
            recentIncidents,
            devices
        );
    }
}
