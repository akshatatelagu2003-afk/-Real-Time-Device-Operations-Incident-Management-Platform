package com.deviceops.simulator;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class EventSender {

    private final String backendBaseUrl;
    private final String apiKey;
    private final HttpClient httpClient;

    public EventSender(String backendBaseUrl, String apiKey) {
        this.backendBaseUrl = backendBaseUrl.replaceAll("/+$", "");
        this.apiKey = apiKey;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .build();
    }

    public record SendResult(boolean success, int statusCode, String body) {}

    public SendResult send(SimulatedEvent event) {
        return sendRawJson(event.toJson());
    }

    public SendResult sendRawJson(String json) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(backendBaseUrl + "/api/events"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .header("X-Device-API-Key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();
            boolean ok = code >= 200 && code < 300;
            return new SendResult(ok, code, response.body());
        } catch (Exception e) {
            return new SendResult(false, 0, e.getMessage());
        }
    }

    public SendResult fetchDevices() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(backendBaseUrl + "/api/devices"))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .header("X-Device-API-Key", apiKey)
                .GET()
                .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();
            boolean ok = code >= 200 && code < 300;
            return new SendResult(ok, code, response.body());
        } catch (Exception e) {
            return new SendResult(false, 0, e.getMessage());
        }
    }

    public String getBackendBaseUrl() {
        return backendBaseUrl;
    }
}
