package com.deviceops.service;

import com.deviceops.exception.ApiException;
import com.deviceops.model.entity.Incident;
import com.deviceops.model.entity.NotificationDelivery;
import com.deviceops.repository.NotificationDeliveryRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dispatches external operator notifications (webhook / on-call email) when incidents are created.
 * Failures are isolated and persisted for retry so notification outages never block incident creation.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationDeliveryRepository repository;
    private final LiveUpdatePublisher publisher;
    private final ObjectMapper objectMapper;
    private final String webhookUrl;
    private final HttpClient httpClient;
    private final AtomicBoolean simulateOutage = new AtomicBoolean(false);

    public NotificationService(
        NotificationDeliveryRepository repository,
        LiveUpdatePublisher publisher,
        ObjectMapper objectMapper,
        @Value("${app.notifications.webhook-url:}") String webhookUrl
    ) {
        this.repository = repository;
        this.publisher = publisher;
        this.objectMapper = objectMapper;
        this.webhookUrl = webhookUrl != null ? webhookUrl.trim() : "";
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    }

    public boolean isSimulateOutage() {
        return simulateOutage.get();
    }

    public boolean setSimulateOutage(boolean outage) {
        simulateOutage.set(outage);
        log.warn("Notification service outage simulation set to {}", outage);
        return outage;
    }

    @Transactional
    public NotificationDelivery notifyIncident(Incident incident) {
        NotificationDelivery delivery = new NotificationDelivery();
        delivery.setIncidentId(incident.getId());
        delivery.setIncidentCode(incident.getIncidentCode());
        delivery.setDeviceId(incident.getDeviceId());
        delivery.setChannel(webhookUrl.isEmpty() ? "ONCALL_WEBHOOK" : "HTTP_WEBHOOK");
        delivery.setRecipient(webhookUrl.isEmpty() ? "oncall-ops@deviceops.local" : webhookUrl);
        delivery.setAttemptCount(1);

        attemptDispatch(delivery, incident.getTitle(), incident.getSeverity().name());
        delivery = repository.save(delivery);
        publisher.publish("NOTIFICATION_UPDATED", delivery);
        return delivery;
    }

    @Transactional
    public NotificationDelivery retryDelivery(Long id) {
        NotificationDelivery delivery = repository.findById(id)
            .orElseThrow(() -> ApiException.notFound("Notification delivery not found: " + id));
        delivery.setAttemptCount(delivery.getAttemptCount() + 1);
        attemptDispatch(delivery, "Retry for " + delivery.getIncidentCode(), "RETRY");
        delivery = repository.save(delivery);
        publisher.publish("NOTIFICATION_UPDATED", delivery);
        return delivery;
    }

    @Transactional
    public int retryAllFailed() {
        List<NotificationDelivery> failed = repository.findByStatusOrderByCreatedAtAsc("FAILED");
        int succeeded = 0;
        for (NotificationDelivery delivery : failed) {
            delivery.setAttemptCount(delivery.getAttemptCount() + 1);
            attemptDispatch(delivery, "Batch retry for " + delivery.getIncidentCode(), "RETRY");
            repository.save(delivery);
            if ("DELIVERED".equals(delivery.getStatus())) {
                succeeded++;
            }
        }
        if (!failed.isEmpty()) {
            publisher.publish("NOTIFICATION_UPDATED", Map.of("retried", failed.size(), "succeeded", succeeded));
        }
        return succeeded;
    }

    @Transactional(readOnly = true)
    public List<NotificationDelivery> listRecent() {
        return repository.findTop50ByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public List<NotificationDelivery> listByIncident(Long incidentId) {
        return repository.findByIncidentIdOrderByCreatedAtDesc(incidentId);
    }

    private void attemptDispatch(NotificationDelivery delivery, String title, String severity) {
        if (simulateOutage.get()) {
            delivery.setStatus("FAILED");
            delivery.setErrorMessage("External notification service unavailable (503 Service Unavailable - simulated outage)");
            log.error("Notification delivery FAILED for {} (attempt {}): simulated outage",
                delivery.getIncidentCode(), delivery.getAttemptCount());
            return;
        }

        if (webhookUrl.isEmpty()) {
            delivery.setStatus("DELIVERED");
            delivery.setErrorMessage(null);
            delivery.setDeliveredAt(Instant.now());
            log.info("Notification DELIVERED for {} to {} (attempt {})",
                delivery.getIncidentCode(), delivery.getRecipient(), delivery.getAttemptCount());
            return;
        }

        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("incidentCode", delivery.getIncidentCode());
            body.put("deviceId", delivery.getDeviceId());
            body.put("severity", severity);
            body.put("title", title);
            body.put("timestamp", Instant.now().toString());

            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(webhookUrl))
                .timeout(Duration.ofSeconds(4))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                delivery.setStatus("DELIVERED");
                delivery.setErrorMessage(null);
                delivery.setDeliveredAt(Instant.now());
            } else {
                delivery.setStatus("FAILED");
                delivery.setErrorMessage("Webhook returned HTTP " + resp.statusCode());
            }
        } catch (Exception ex) {
            delivery.setStatus("FAILED");
            delivery.setErrorMessage("Webhook unreachable: " + ex.getMessage());
            log.error("Notification webhook failed for {}: {}", delivery.getIncidentCode(), ex.getMessage());
        }
    }
}
