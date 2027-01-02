package com.deviceops.simulator;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

public class SimulatorApplication {

    public static void main(String[] args) throws IOException {
        String backendUrl = getEnv("BACKEND_URL", "http://localhost:8080");
        String apiKey = getEnv("SIMULATOR_API_KEY", "devops-device-key-2026");
        String bindHost = getEnv("SIMULATOR_BIND_HOST", "127.0.0.1");
        int controlPort = Integer.parseInt(getEnv("SIMULATOR_PORT", "8090"));
        long intervalSeconds = Long.parseLong(getEnv("SIMULATOR_INTERVAL_SECONDS", "3"));
        boolean autoStart = Boolean.parseBoolean(getEnv("SIMULATOR_AUTO_START", "true"));

        SimulatorManager manager = new SimulatorManager(backendUrl, apiKey, intervalSeconds);
        manager.startScheduler(autoStart);

        HttpServer server = HttpServer.create(new InetSocketAddress(bindHost, controlPort), 0);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.createContext("/", exchange -> handleRequest(exchange, manager));
        server.start();

        System.out.println("============================================================");
        System.out.println("  Device Operations Platform - Java Device Simulator");
        System.out.println("============================================================");
        System.out.println("  Backend API   : " + backendUrl);
        System.out.println("  Control Server: http://localhost:" + controlPort);
        System.out.println("  Interval      : " + intervalSeconds + "s | Devices: " + manager.getDevices().size());
        System.out.println("  Auto-Start    : " + autoStart);
        System.out.println("------------------------------------------------------------");
        System.out.println("  CLI Commands  : list | start <id|all> | stop <id|all>");
        System.out.println("                  disconnect <id> | reconnect <id>");
        System.out.println("                  spike <id> [temp] | error <id> | quit");
        System.out.println("============================================================");

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(0);
            manager.shutdown();
        }));

        // Run interactive CLI loop when attached to an interactive console
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(System.in))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                String[] parts = trimmed.split("\\s+");
                String cmd = parts[0].toLowerCase();

                if (cmd.equals("quit") || cmd.equals("exit")) {
                    System.out.println("Shutting down simulator...");
                    server.stop(0);
                    manager.shutdown();
                    return;
                }
                executeCliCommand(manager, parts);
            }
        }
    }

    private static void executeCliCommand(SimulatorManager manager, String[] parts) {
        String cmd = parts[0].toLowerCase();
        String target = parts.length > 1 ? parts[1].toUpperCase() : "";

        switch (cmd) {
            case "list" -> manager.getDevices().forEach(d ->
                System.out.printf("  %-8s running=%-5s connected=%-5s buffer=%d%n",
                    d.getDeviceId(), d.isRunning(), d.isConnected(), d.getBufferSize()));
            case "start" -> {
                if ("ALL".equals(target) || target.isEmpty()) {
                    manager.startAll();
                    System.out.println("Started all simulated devices.");
                } else {
                    SimulatedDevice d = manager.getDevice(target);
                    if (d != null) { d.start(); System.out.println("Started " + target); }
                    else System.out.println("Unknown device: " + target);
                }
            }
            case "stop" -> {
                if ("ALL".equals(target) || target.isEmpty()) {
                    manager.stopAll();
                    System.out.println("Stopped all simulated devices.");
                } else {
                    SimulatedDevice d = manager.getDevice(target);
                    if (d != null) { d.stop(); System.out.println("Stopped " + target); }
                    else System.out.println("Unknown device: " + target);
                }
            }
            case "disconnect" -> {
                SimulatedDevice d = manager.getDevice(target);
                if (d != null) d.disconnect();
                else System.out.println("Usage: disconnect <DEV-101>");
            }
            case "reconnect" -> {
                SimulatedDevice d = manager.getDevice(target);
                if (d != null) d.reconnectAndReplay();
                else System.out.println("Usage: reconnect <DEV-101>");
            }
            case "spike" -> {
                SimulatedDevice d = manager.getDevice(target);
                if (d != null) {
                    try {
                        double temp = parts.length > 2 ? Double.parseDouble(parts[2]) : 92.5;
                        String id = d.emitTemperatureSpike(temp);
                        System.out.println("Emitted temp spike " + temp + "°C -> " + id);
                    } catch (NumberFormatException e) {
                        System.out.println("Invalid temperature value: " + parts[2]);
                    }
                } else System.out.println("Usage: spike <DEV-101> [temp]");
            }
            case "error" -> {
                SimulatedDevice d = manager.getDevice(target);
                if (d != null) {
                    String id = d.emitError();
                    System.out.println("Emitted ERROR event -> " + id);
                } else System.out.println("Usage: error <DEV-101>");
            }
            default -> System.out.println("Unknown command: " + cmd);
        }
    }

    private static void handleRequest(HttpExchange ex, SimulatorManager manager) throws IOException {
        String allowedOrigin = getEnv("SIMULATOR_ALLOWED_ORIGIN", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", allowedOrigin);
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");

        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(204, -1);
            return;
        }

        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();

        if ("GET".equals(method) && (path.equals("/status") || path.equals("/api/simulator/status"))) {
            sendJson(ex, 200, manager.toStatusJson());
            return;
        }

        if ("POST".equals(method) && path.equals("/start-all")) {
            manager.startAll();
            sendJson(ex, 200, manager.toStatusJson());
            return;
        }

        if ("POST".equals(method) && path.equals("/stop-all")) {
            manager.stopAll();
            sendJson(ex, 200, manager.toStatusJson());
            return;
        }

        if ("POST".equals(method) && path.equals("/anomalies/toggle")) {
            boolean next = !manager.isAutoAnomalies();
            manager.setAutoAnomalies(next);
            sendJson(ex, 200, manager.toStatusJson());
            return;
        }

        if ("POST".equals(method) && path.equals("/sync")) {
            manager.syncFromBackend(true);
            sendJson(ex, 200, manager.toStatusJson());
            return;
        }

        if ("POST".equals(method) && path.equals("/devices")) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String id = SimulatorManager.extractJsonString(body, "deviceId");
            if (id == null || id.isBlank()) {
                sendJson(ex, 400, "{\"error\":\"deviceId is required\"}");
                return;
            }
            String name = SimulatorManager.extractJsonString(body, "deviceName");
            String location = SimulatorManager.extractJsonString(body, "location");
            double baselineTemp = SimulatorManager.extractJsonDouble(body, "baselineTemp", 50.0);
            SimulatedDevice created = manager.addDevice(id, name, location, baselineTemp);
            sendJson(ex, 201, created.toStatusJson());
            return;
        }

        if ("DELETE".equals(method) && path.startsWith("/devices/")) {
            String id = path.substring("/devices/".length()).trim();
            if (id.isEmpty() || id.contains("/")) {
                sendJson(ex, 400, "{\"error\":\"Invalid deviceId\"}");
                return;
            }
            boolean removed = manager.removeDevice(id);
            if (!removed) {
                sendJson(ex, 404, "{\"error\":\"Device not found in simulator\"}");
                return;
            }
            sendJson(ex, 200, manager.toStatusJson());
            return;
        }

        // /devices/{deviceId}/{action}
        if ("POST".equals(method) && path.startsWith("/devices/")) {
            String[] segments = path.substring("/devices/".length()).split("/");
            if (segments.length == 2) {
                SimulatedDevice device = manager.getDevice(segments[0]);
                if (device == null) {
                    sendJson(ex, 404, "{\"error\":\"Device not found in simulator\"}");
                    return;
                }
                String action = segments[1].toLowerCase();
                switch (action) {
                    case "start" -> device.start();
                    case "stop" -> device.stop();
                    case "disconnect" -> device.disconnect();
                    case "reconnect" -> {
                        int replayed = device.reconnectAndReplay();
                        sendJson(ex, 200, "{\"replayed\":" + replayed + ",\"device\":" + device.toStatusJson() + "}");
                        return;
                    }
                    case "spike" -> device.emitTemperatureSpike(88.0 + Math.random() * 14.0);
                    case "error" -> device.emitError();
                    case "duplicate" -> device.replayDuplicateLastEvent();
                    default -> {
                        sendJson(ex, 400, "{\"error\":\"Unknown action: " + action + "\"}");
                        return;
                    }
                }
                sendJson(ex, 200, device.toStatusJson());
                return;
            }
        }

        sendJson(ex, 404, "{\"error\":\"Not found\"}");
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String getEnv(String key, String fallback) {
        String val = System.getenv(key);
        return (val != null && !val.isBlank()) ? val : fallback;
    }
}
