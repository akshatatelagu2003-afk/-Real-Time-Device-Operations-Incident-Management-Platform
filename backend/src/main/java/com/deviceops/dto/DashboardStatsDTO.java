package com.deviceops.dto;

import java.util.List;
import java.util.Map;

public record DashboardStatsDTO(
    long totalDevices,
    long onlineDevices,
    long offlineDevices,
    long warningDevices,
    long errorDevices,
    long activeIncidents,
    long openIncidents,
    long acknowledgedIncidents,
    long resolvedIncidents,
    long totalEvents,
    long delayedEvents,
    long outOfOrderEvents,
    long enabledRules,
    Map<String, Long> activeIncidentsBySeverity,
    Map<String, Long> deviceStatusCounts,
    List<EventDTOs.EventResponse> recentEvents,
    List<IncidentDTOs.IncidentResponse> recentIncidents,
    List<DeviceDTOs.DeviceResponse> devices
) {}
