package com.deviceops.simulator;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SimulatorManager {

    private static final Pattern DEVICE_OBJ_PATTERN = Pattern.compile("\\{[^{}]*\\}");

    private final Map<String, SimulatedDevice> devices = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Set<String> manuallyRemoved = Collections.synchronizedSet(new HashSet<>());
    private final EventSender sender;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "device-sim-loop");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean autoAnomalies = new AtomicBoolean(true);
    private final AtomicBoolean autoStartNew = new AtomicBoolean(true);
    private final AtomicLong lastSyncEpochMs = new AtomicLong(0);
    private final long intervalSeconds;

    public SimulatorManager(String backendUrl, String apiKey, long intervalSeconds) {
        this.sender = new EventSender(backendUrl, apiKey);
        this.intervalSeconds = intervalSeconds;
    }

    public void startScheduler(boolean autoStartDevices) {
        this.autoStartNew.set(autoStartDevices);
        syncFromBackend(false);
        if (autoStartDevices) {
            startAll();
        }
        scheduler.scheduleAtFixedRate(this::runTick, 1, intervalSeconds, TimeUnit.SECONDS);
    }

    private void runTick() {
        long now = System.currentTimeMillis();
        if (now - lastSyncEpochMs.get() >= 15000) {
            syncFromBackend(false);
        }
        boolean anomalies = autoAnomalies.get();
        List<SimulatedDevice> snapshot;
        synchronized (devices) {
            snapshot = new ArrayList<>(devices.values());
        }
        for (SimulatedDevice device : snapshot) {
            try {
                device.tick(anomalies);
            } catch (Exception e) {
                System.err.println("[SIM] Tick error for " + device.getDeviceId() + ": " + e.getMessage());
            }
        }
    }

    public synchronized int syncFromBackend(boolean clearManualRemovals) {
        lastSyncEpochMs.set(System.currentTimeMillis());
        if (clearManualRemovals) {
            manuallyRemoved.clear();
        }

        EventSender.SendResult res = sender.fetchDevices();
        if (!res.success() || res.body() == null || res.body().isBlank()) {
            System.err.println("[SIM] Backend device sync skipped (HTTP " + res.statusCode() + "): " + res.body());
            return 0;
        }

        int added = 0;
        Set<String> backendIds = new HashSet<>();
        Matcher objMatcher = DEVICE_OBJ_PATTERN.matcher(res.body());
        while (objMatcher.find()) {
            String obj = objMatcher.group();
            String id = extractJsonString(obj, "deviceId");
            if (id == null || id.isBlank()) continue;
            id = id.trim().toUpperCase();
            backendIds.add(id);

            if (manuallyRemoved.contains(id) || devices.containsKey(id)) {
                continue;
            }
            String name = extractJsonString(obj, "deviceName");
            String location = extractJsonString(obj, "location");
            double baseline = extractJsonDouble(obj, "currentTemperature", 50.0);

            SimulatedDevice dev = new SimulatedDevice(
                id,
                name != null && !name.isBlank() ? name : id,
                location != null && !location.isBlank() ? location : "Factory Floor",
                baseline,
                sender
            );
            if (autoStartNew.get()) {
                dev.start();
            }
            devices.put(id, dev);
            added++;
        }

        if (!backendIds.isEmpty()) {
            synchronized (devices) {
                devices.entrySet().removeIf(e -> !backendIds.contains(e.getKey()) && !manuallyRemoved.contains(e.getKey()));
            }
        }

        if (added > 0) {
            System.out.println("[SIM] Synced " + added + " device(s) from backend (total=" + devices.size() + ")");
        }
        return added;
    }

    public SimulatedDevice addDevice(String id, String name, String location, double baselineTemp) {
        String normalizedId = id.trim().toUpperCase();
        manuallyRemoved.remove(normalizedId);
        SimulatedDevice existing = devices.get(normalizedId);
        if (existing != null) {
            return existing;
        }
        SimulatedDevice dev = new SimulatedDevice(
            normalizedId,
            name != null && !name.isBlank() ? name.trim() : normalizedId,
            location != null && !location.isBlank() ? location.trim() : "Factory Floor",
            baselineTemp > 0 ? baselineTemp : 50.0,
            sender
        );
        if (autoStartNew.get()) {
            dev.start();
        }
        devices.put(normalizedId, dev);
        return dev;
    }

    public boolean removeDevice(String id) {
        String normalizedId = id.trim().toUpperCase();
        SimulatedDevice removed = devices.remove(normalizedId);
        if (removed != null) {
            removed.stop();
            manuallyRemoved.add(normalizedId);
            return true;
        }
        return false;
    }

    public Collection<SimulatedDevice> getDevices() {
        synchronized (devices) {
            return new ArrayList<>(devices.values());
        }
    }

    public SimulatedDevice getDevice(String id) {
        return devices.get(id.trim().toUpperCase());
    }

    public void startAll() {
        autoStartNew.set(true);
        getDevices().forEach(SimulatedDevice::start);
    }

    public void stopAll() {
        autoStartNew.set(false);
        getDevices().forEach(SimulatedDevice::stop);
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
        for (SimulatedDevice d : getDevices()) {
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

    static String extractJsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        if (m.find()) {
            return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
        }
        return null;
    }

    static double extractJsonDouble(String json, String key, double fallback) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)").matcher(json);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }
}
