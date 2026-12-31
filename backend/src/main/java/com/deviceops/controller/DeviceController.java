package com.deviceops.controller;

import com.deviceops.dto.DeviceDTOs;
import com.deviceops.dto.EventDTOs;
import com.deviceops.service.DeviceService;
import com.deviceops.service.EventIngestionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {

    private final DeviceService deviceService;
    private final EventIngestionService eventService;

    public DeviceController(DeviceService deviceService, EventIngestionService eventService) {
        this.deviceService = deviceService;
        this.eventService = eventService;
    }

    @GetMapping
    public ResponseEntity<List<DeviceDTOs.DeviceResponse>> listDevices() {
        return ResponseEntity.ok(deviceService.listDevices());
    }

    @GetMapping("/{deviceId}")
    public ResponseEntity<DeviceDTOs.DeviceResponse> getDevice(@PathVariable String deviceId) {
        return ResponseEntity.ok(deviceService.getDevice(deviceId));
    }

    @GetMapping("/{deviceId}/events")
    public ResponseEntity<List<EventDTOs.EventResponse>> getDeviceEvents(
        @PathVariable String deviceId,
        @RequestParam(defaultValue = "25") int limit
    ) {
        return ResponseEntity.ok(eventService.listRecentEvents(deviceId, null, limit));
    }

    @PostMapping
    public ResponseEntity<DeviceDTOs.DeviceResponse> createDevice(
        @Valid @RequestBody DeviceDTOs.CreateDeviceRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(deviceService.createDevice(request));
    }

    @PutMapping("/{deviceId}")
    public ResponseEntity<DeviceDTOs.DeviceResponse> updateDevice(
        @PathVariable String deviceId,
        @Valid @RequestBody DeviceDTOs.UpdateDeviceRequest request
    ) {
        return ResponseEntity.ok(deviceService.updateDevice(deviceId, request));
    }

    @DeleteMapping("/{deviceId}")
    public ResponseEntity<Void> deleteDevice(@PathVariable String deviceId) {
        deviceService.deleteDevice(deviceId);
        return ResponseEntity.noContent().build();
    }
}
