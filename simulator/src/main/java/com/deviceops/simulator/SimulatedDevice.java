package com.deviceops.simulator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class SimulatedDevice {

    private static final int MAX_BUFFER_SIZE = 10_000;
    private static final long MAX_BACKOFF_SECONDS = 30;

    private record BufferedItem(String eventId, String rawJson) {}

    private final String deviceId;
    private final String deviceName;
    private final String location;
    private final double baselineTemp;
    private final EventSender sender;
    private final Path bufferFile;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean connected = new AtomicBoolean(true);
    private final ConcurrentLinkedDeque<BufferedItem> buffer = new ConcurrentLinkedDeque<>();
    private final Object diskLock = new Object();

    private final AtomicLong sentCount = new AtomicLong(0);
    private final AtomicLong replayedCount = new AtomicLong(0);
    private final AtomicLong errorCount = new AtomicLong(0);
    private final AtomicLong droppedCount = new AtomicLong(0);
    private final AtomicInteger tickCounter = new AtomicInteger(0);
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);

    private volatile double lastTemperature;
    private volatile String lastEventId = "";
    private volatile String lastResult = "Idle";
    private volatile Instant lastActivityAt = null;
    private volatile Instant nextRetryAt = Instant.EPOCH;

    private static final String[] ERROR_MESSAGES = {
        "Coolant flow pressure drop detected",
        "Motor actuator overload fault",
        "Sensor bus timeout on channel 3",
        "Power supply voltage fluctuation",
        "Bearing vibration threshold exceeded"
    };

    public SimulatedDevice(String deviceId, String deviceName, String location, double baselineTemp, EventSender sender) {
        this.deviceId = deviceId;
        this.deviceName = deviceName;
        this.location = location;
        this.baselineTemp = baselineTemp;
        this.lastTemperature = baselineTemp;
        this.sender = sender;
        this.bufferFile = Path.of("data", "buffer-" + deviceId + ".jsonl");
        loadBufferFromDisk();
    }

    public void start() {
        running.set(true);
        lastResult = connected.get() ? "Running (online)" : "Running (disconnected - buffering)";
    }

    public void stop() {
        running.set(false);
        lastResult = "Stopped";
    }

    public void disconnect() {
        connected.set(false);
        lastResult = "Disconnected (buffering events)";
        System.out.printf("[SIM] %s DISCONNECTED - events will be buffered to %s%n", deviceId, bufferFile);
    }

    public int reconnectAndReplay() {
        connected.set(true);
        consecutiveFailures.set(0);
        nextRetryAt = Instant.EPOCH;
        int replayed = drainBuffer();
        lastActivityAt = Instant.now();
        lastResult = replayed > 0
            ? String.format("Reconnected & replayed %d buffered events (%d remaining)", replayed, buffer.size())
            : (buffer.isEmpty() ? "Reconnected (buffer empty)" : "Reconnected (backend still unavailable; " + buffer.size() + " retained)");
        System.out.printf("[SIM] %s RECONNECTED - replayed=%d, remaining=%d%n", deviceId, replayed, buffer.size());
        return replayed;
    }

    public void tick(boolean autoAnomaliesEnabled) {
        if (!running.get()) {
            return;
        }
        if (connected.get() && !buffer.isEmpty() && !Instant.now().isBefore(nextRetryAt)) {
            drainBuffer();
        }

        int tick = tickCounter.incrementAndGet();
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        if (autoAnomaliesEnabled && rng.nextDouble() < 0.06) {
            emitTemperatureSpike(84.0 + rng.nextDouble(0.0, 16.0));
            return;
        }
        if (autoAnomaliesEnabled && rng.nextDouble() < 0.03) {
            emitError();
            return;
        }

        if (tick % 4 == 0) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("status", "ONLINE");
            payload.put("uptimeTicks", tick);
            payload.put("firmware", "v2.4");
            payload.put("batteryPct", 92 + rng.nextInt(9));
            deliverOrBuffer(createEvent("STATUS", payload));
        } else {
            double jitter = rng.nextDouble(-2.8, 3.2);
            double temp = round1(Math.max(5.0, baselineTemp + jitter));
            lastTemperature = temp;
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("temperature", temp);
            payload.put("unit", "C");
            payload.put("humidity", round1(38.0 + rng.nextDouble(0.0, 22.0)));
            deliverOrBuffer(createEvent("TEMPERATURE", payload));
        }
    }

    public String emitTemperatureSpike(double temperature) {
        double rounded = round1(temperature);
        lastTemperature = rounded;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("temperature", rounded);
        payload.put("unit", "C");
        payload.put("anomaly", true);
        payload.put("note", "Manual/simulated abnormal temperature spike");
        SimulatedEvent evt = createEvent("TEMPERATURE", payload);
        deliverOrBuffer(evt);
        return evt.eventId();
    }

    public String emitError() {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        String code = "E-" + (400 + rng.nextInt(199));
        String message = ERROR_MESSAGES[rng.nextInt(ERROR_MESSAGES.length)];
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("errorCode", code);
        payload.put("message", message);
        payload.put("severityHint", "HIGH");
        SimulatedEvent evt = createEvent("ERROR", payload);
        deliverOrBuffer(evt);
        return evt.eventId();
    }

    /** Sends the previous event ID again to demonstrate duplicate-event prevention. */
    public boolean replayDuplicateLastEvent() {
        double temp = round1(lastTemperature);
        if (lastEventId == null || lastEventId.isBlank()) {
            emitTemperatureSpike(temp);
            return false;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("temperature", temp);
        payload.put("unit", "C");
        payload.put("duplicateTest", true);
        SimulatedEvent dup = new SimulatedEvent(lastEventId, deviceId, "TEMPERATURE", Instant.now(), payload);
        EventSender.SendResult result = sender.send(dup);
        lastResult = result.success()
            ? "Duplicate test sent (HTTP " + result.statusCode() + ")"
            : "Duplicate test failed: " + result.body();
        return result.success();
    }

    private SimulatedEvent createEvent(String type, Map<String, Object> payload) {
        String evtId = deviceId + "-" + type.substring(0, 3) + "-" + UUID.randomUUID().toString().toUpperCase();
        return new SimulatedEvent(evtId, deviceId, type, Instant.now(), payload);
    }

    private void deliverOrBuffer(SimulatedEvent event) {
        lastEventId = event.eventId();
        lastActivityAt = Instant.now();
        String json = event.toJson();

        if (!connected.get()) {
            enqueueBuffered(new BufferedItem(event.eventId(), json));
            lastResult = "Buffered offline (" + buffer.size() + " queued)";
            return;
        }

        // Preserve chronological order: if backlog exists, enqueue behind it
        if (!buffer.isEmpty()) {
            enqueueBuffered(new BufferedItem(event.eventId(), json));
            lastResult = "Queued behind " + buffer.size() + " pending event(s)";
            return;
        }

        EventSender.SendResult result = sender.sendRawJson(json);
        if (result.success()) {
            sentCount.incrementAndGet();
            consecutiveFailures.set(0);
            lastResult = "Sent " + event.eventType() + " (HTTP " + result.statusCode() + ")";
        } else if (result.statusCode() >= 400 && result.statusCode() < 500 && result.statusCode() != 429) {
            errorCount.incrementAndGet();
            lastResult = "Rejected by backend (HTTP " + result.statusCode() + ")";
        } else {
            errorCount.incrementAndGet();
            scheduleBackoff();
            enqueueBuffered(new BufferedItem(event.eventId(), json));
            lastResult = "Backend unreachable - buffered (" + buffer.size() + " queued)";
            System.out.printf("[SIM] %s delivery failed (%s); buffered event %s%n",
                deviceId, result.body(), event.eventId());
        }
    }

    private int drainBuffer() {
        int replayed = 0;
        BufferedItem head;
        while ((head = buffer.peekFirst()) != null) {
            EventSender.SendResult result = sender.sendRawJson(head.rawJson());
            if (result.success()) {
                buffer.pollFirst();
                replayed++;
                replayedCount.incrementAndGet();
                sentCount.incrementAndGet();
                consecutiveFailures.set(0);
            } else if (result.statusCode() >= 400 && result.statusCode() < 500 && result.statusCode() != 429) {
                // Permanent client/schema error: quarantine by removing from head and logging
                buffer.pollFirst();
                errorCount.incrementAndGet();
                System.err.printf("[SIM] %s quarantined invalid buffered event %s (HTTP %d)%n",
                    deviceId, head.eventId(), result.statusCode());
            } else {
                scheduleBackoff();
                break;
            }
        }
        if (replayed > 0) {
            rewriteBufferFile();
        }
        return replayed;
    }

    private void enqueueBuffered(BufferedItem item) {
        synchronized (diskLock) {
            if (buffer.size() >= MAX_BUFFER_SIZE) {
                droppedCount.incrementAndGet();
                System.err.printf("[SIM] %s buffer full (%d); dropping oldest event to bound disk/RAM%n",
                    deviceId, MAX_BUFFER_SIZE);
                buffer.pollFirst();
                buffer.offerLast(item);
                rewriteBufferFile();
                return;
            }
            buffer.offerLast(item);
            try {
                Files.createDirectories(bufferFile.getParent());
                Files.writeString(
                    bufferFile,
                    item.rawJson() + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
                );
            } catch (IOException e) {
                System.err.printf("[SIM] %s failed to append buffer file: %s%n", deviceId, e.getMessage());
            }
        }
    }

    private void loadBufferFromDisk() {
        synchronized (diskLock) {
            if (!Files.exists(bufferFile)) {
                return;
            }
            try {
                List<String> lines = Files.readAllLines(bufferFile, StandardCharsets.UTF_8);
                for (String line : lines) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty()) {
                        buffer.offerLast(new BufferedItem("disk-restored", trimmed));
                    }
                }
                if (!buffer.isEmpty()) {
                    System.out.printf("[SIM] %s restored %d buffered event(s) from %s%n",
                        deviceId, buffer.size(), bufferFile);
                }
            } catch (IOException e) {
                System.err.printf("[SIM] %s failed to load buffer file: %s%n", deviceId, e.getMessage());
            }
        }
    }

    private void rewriteBufferFile() {
        synchronized (diskLock) {
            try {
                if (buffer.isEmpty()) {
                    Files.deleteIfExists(bufferFile);
                    return;
                }
                Files.createDirectories(bufferFile.getParent());
                List<String> lines = new ArrayList<>(buffer.size());
                for (BufferedItem item : buffer) {
                    lines.add(item.rawJson());
                }
                Files.write(bufferFile, lines, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            } catch (IOException e) {
                System.err.printf("[SIM] %s failed to compact buffer file: %s%n", deviceId, e.getMessage());
            }
        }
    }

    private void scheduleBackoff() {
        int failures = consecutiveFailures.incrementAndGet();
        long delaySec = Math.min(MAX_BACKOFF_SECONDS, 1L << Math.min(failures, 5));
        nextRetryAt = Instant.now().plusSeconds(delaySec);
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    public String getDeviceId() { return deviceId; }
    public String getDeviceName() { return deviceName; }
    public boolean isRunning() { return running.get(); }
    public boolean isConnected() { return connected.get(); }
    public int getBufferSize() { return buffer.size(); }

    public String toStatusJson() {
        return "{"
            + "\"deviceId\":\"" + SimulatedEvent.escape(deviceId) + "\","
            + "\"deviceName\":\"" + SimulatedEvent.escape(deviceName) + "\","
            + "\"location\":\"" + SimulatedEvent.escape(location) + "\","
            + "\"running\":" + running.get() + ","
            + "\"connected\":" + connected.get() + ","
            + "\"bufferSize\":" + buffer.size() + ","
            + "\"sentCount\":" + sentCount.get() + ","
            + "\"replayedCount\":" + replayedCount.get() + ","
            + "\"errorCount\":" + errorCount.get() + ","
            + "\"droppedCount\":" + droppedCount.get() + ","
            + "\"lastTemperature\":" + lastTemperature + ","
            + "\"lastEventId\":\"" + SimulatedEvent.escape(lastEventId) + "\","
            + "\"lastResult\":\"" + SimulatedEvent.escape(lastResult) + "\","
            + "\"lastActivityAt\":" + (lastActivityAt != null ? "\"" + lastActivityAt + "\"" : "null")
            + "}";
    }
}
