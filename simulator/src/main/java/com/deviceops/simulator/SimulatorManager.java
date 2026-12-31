package com.deviceops.simulator;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class SimulatorManager {

    private final Map<String, SimulatedDevice> devices = new LinkedHashMap<>();
    private final EventSender sender;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "device-sim-loop");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean autoAnomalies = new AtomicBoolean(true);
    private final long intervalSeconds;

    public SimulatorManager(String backendUrl, String apiKey, long intervalSeconds) {
        this.sender = new EventSender(backendUrl, apiKey);
        this.intervalSeconds = intervalSeconds;

        register("DEV-101", "Hydraulic Press A1", "Plant A - Bay 1", 58.0);
        register("DEV-102", "CNC Milling Unit B2", "Plant A - Bay 3", 52.0);
        register("DEV-103", "Boiler Furnace C1", "Plant B - Thermal Hall", 71.0);
        register("DEV-104", "Cold Storage Compressor", "Warehouse North", 24.0);
        register("DEV-105", "Robotic Welding Arm R4", "Plant B - Assembly Line 2", 62.0);
        register("DEV-106", "Packaging Conveyor P6", "Distribution Hub East", 44.0);
    }

    private void register(String id, String name, String location, double baselineTemp) {
        devices.put(id, new SimulatedDevice(id, name, location, baselineTemp, sender));
    }

    public void startScheduler(boolean autoStartDevices) {
        if (autoStartDevices) {
            startAll();
        }
        scheduler.scheduleAtFixedRate(this::runTick, 1, intervalSeconds, TimeUnit.SECONDS);
    }

    private void runTick() {
        boolean anomalies = autoAnomalies.get();
        for (SimulatedDevice device : devices.values()) {
            try {
                device.tick(anomalies);
            } catch (Exception e) {
                System.err.println("[SIM] Tick error for " + device.getDeviceId() + ": " + e.getMessage());
            }
        }
    }

    public Collection<SimulatedDevice> getDevices() {
        return devices.values();
    }

    public SimulatedDevice getDevice(String id) {
        return devices.get(id.toUpperCase());
    }

    public void startAll() {
        devices.values().forEach(SimulatedDevice::start);
    }

    public void stopAll() {
        devices.values().forEach(SimulatedDevice::stop);
    }

    public boolean isAutoAnomalies() {
        return autoAnomalies.get();
    }

    public void setAutoAnomalies(boolean enabled) {
        autoAnomalies.set(enabled);
    }

    public String toStatusJson() {
        StringBuilder sb = new StringBuilder(1024);
        sb.append('{');
        sb.append("\"backendUrl\":\"").append(SimulatedEvent.escape(sender.getBackendBaseUrl())).append("\",");
        sb.append("\"intervalSeconds\":").append(intervalSeconds).append(',');
        sb.append("\"autoAnomalies\":").append(autoAnomalies.get()).append(',');
        sb.append("\"devices\":[");
        boolean first = true;
        for (SimulatedDevice d : devices.values()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(d.toStatusJson());
        }
        sb.append("]}");
        return sb.toString();
    }

    public void shutdown() {
        scheduler.shutdownNow();
    }
}
