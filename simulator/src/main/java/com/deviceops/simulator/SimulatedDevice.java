package com.deviceops.simulator;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class SimulatedDevice {

    private final String deviceId;
    private final String deviceName;
    private final String location;
    private final double baselineTemp;
    private final EventSender sender;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean connected = new AtomicBoolean(true);
    private final ConcurrentLinkedQueue<SimulatedEvent> buffer = new ConcurrentLinkedQueue<>();

    private final AtomicLong sentCount = new AtomicLong(0);
    private final AtomicLong replayedCount = new AtomicLong(0);
    private final AtomicLong errorCount = new AtomicLong(0);
    private final AtomicInteger tickCounter = new AtomicInteger(0);

    private volatile double lastTemperature;
    private volatile String lastEventId = "";
    private volatile String lastResult = "Idle";
    private volatile Instant lastActivityAt = null;
    private volatile String lastSentEventJson = null;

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
        System.out.printf("[SIM] %s DISCONNECTED - events will be buffered locally%n", deviceId);
    }

    public int reconnectAndReplay() {
        connected.set(true);
        int replayed = 0;
        int failed = 0;
        List<SimulatedEvent> retryQueue = new ArrayList<>();

        SimulatedEvent buffered;
        while ((buffered = buffer.poll()) != null) {
            EventSender.SendResult result = sender.send(buffered);
            if (result.success()) {
                replayed++;
                replayedCount.incrementAndGet();
                sentCount.incrementAndGet();
                lastSentEventJson = buffered.toJson();
            } else {
                failed++;
                retryQueue.add(buffered);
            }
        }
        // Keep events that couldn't be delivered if backend was temporarily unreachable
        retryQueue.forEach(buffer::offer);

        lastActivityAt = Instant.now();
        lastResult = replayed > 0
            ? String.format("Reconnected & replayed %d buffered events%s", replayed, failed > 0 ? " (" + failed + " retained)" : "")
            : "Reconnected (buffer empty)";
        System.out.printf("[SIM] %s RECONNECTED - replayed=%d, failed=%d%n", deviceId, replayed, failed);
        return replayed;
    }

    public void tick(boolean autoAnomaliesEnabled) {
        if (!running.get()) {
            return;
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
        String evtId = deviceId + "-" + type.substring(0, 3) + "-" +
            UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return new SimulatedEvent(evtId, deviceId, type, Instant.now(), payload);
    }

    private void deliverOrBuffer(SimulatedEvent event) {
        lastEventId = event.eventId();
        lastActivityAt = Instant.now();

        if (!connected.get()) {
            buffer.offer(event);
            // Bound buffer memory to 250 events per device
            while (buffer.size() > 250) {
                buffer.poll();
            }
            lastResult = "Buffered offline (" + buffer.size() + " queued)";
            return;
        }

        EventSender.SendResult result = sender.send(event);
        if (result.success()) {
            sentCount.incrementAndGet();
            lastSentEventJson = event.toJson();
            lastResult = "Sent " + event.eventType() + " (HTTP " + result.statusCode() + ")";
        } else {
            errorCount.incrementAndGet();
            buffer.offer(event);
            lastResult = "Backend unreachable - buffered (" + buffer.size() + " queued)";
            System.out.printf("[SIM] %s delivery failed (%s); buffered event %s%n",
                deviceId, result.body(), event.eventId());
        }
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
            + "\"lastTemperature\":" + lastTemperature + ","
            + "\"lastEventId\":\"" + SimulatedEvent.escape(lastEventId) + "\","
            + "\"lastResult\":\"" + SimulatedEvent.escape(lastResult) + "\","
            + "\"lastActivityAt\":" + (lastActivityAt != null ? "\"" + lastActivityAt + "\"" : "null")
            + "}";
    }
}
