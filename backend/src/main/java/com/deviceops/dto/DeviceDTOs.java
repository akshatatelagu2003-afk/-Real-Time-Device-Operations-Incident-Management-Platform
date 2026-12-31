package com.deviceops.dto;

import com.deviceops.model.enums.DeviceStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class DeviceDTOs {
    private DeviceDTOs() {}

    public record CreateDeviceRequest(
        @NotBlank(message = "Device ID is required")
        @Size(max = 64, message = "Device ID must be at most 64 characters")
        @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "Device ID may only contain letters, numbers, underscores, and hyphens")
        String deviceId,

        @NotBlank(message = "Device name is required")
        @Size(max = 120)
        String deviceName,

        @NotBlank(message = "Location is required")
        @Size(max = 160)
        String location,

        @Size(max = 80)
        String deviceType,

        @Size(max = 40)
        String firmwareVersion
    ) {}

    public record UpdateDeviceRequest(
        @NotBlank(message = "Device name is required")
        @Size(max = 120)
        String deviceName,

        @NotBlank(message = "Location is required")
        @Size(max = 160)
        String location,

        @Size(max = 80)
        String deviceType,

        @Size(max = 40)
        String firmwareVersion,

        DeviceStatus status
    ) {}

    public record DeviceResponse(
        Long id,
        String deviceId,
        String deviceName,
        String location,
        String deviceType,
        DeviceStatus status,
        Double currentTemperature,
        String firmwareVersion,
        Instant lastSeen,
        Instant lastEventTimestamp,
        Instant offlineSince,
        Instant createdAt,
        Instant updatedAt
    ) {}
}
