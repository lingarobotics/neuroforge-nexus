package com.neuroforge.nexus.cicd.api;

import com.neuroforge.nexus.cicd.domain.CicdWebhookEvent;
import com.neuroforge.nexus.cicd.service.WebhookProcessingService;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Inbound provider webhook endpoints secured via HMAC signatures / shared secrets.
 */
@RestController
@RequestMapping("/api/v1/cicd/webhooks")
public class CicdWebhookController {
    private final WebhookProcessingService webhookService;

    public CicdWebhookController(WebhookProcessingService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping("/github")
    public ResponseEntity<Map<String, Object>> receiveGitHubWebhook(
            @RequestHeader(name = "X-GitHub-Delivery", required = false) String deliveryId,
            @RequestHeader(name = "X-GitHub-Event", required = false) String eventType,
            @RequestHeader(name = "X-Hub-Signature-256", required = false) String signature256,
            @RequestBody String rawBody) {
        CicdWebhookEvent processed = webhookService.processGitHubWebhook(deliveryId, eventType, signature256, rawBody);
        return ResponseEntity.ok(Map.of(
                "deliveryId", processed.deliveryId,
                "status", processed.processingStatus.name(),
                "note", processed.processingNote == null ? "" : processed.processingNote
        ));
    }

    @PostMapping("/jenkins")
    public ResponseEntity<Map<String, Object>> receiveJenkinsWebhook(
            @RequestHeader(name = "X-Jenkins-Delivery", required = false) String deliveryId,
            @RequestHeader(name = "X-NeuroForge-Webhook-Secret", required = false) String secretHeader,
            @RequestBody String rawBody) {
        CicdWebhookEvent processed = webhookService.processJenkinsWebhook(deliveryId, secretHeader, rawBody);
        return ResponseEntity.ok(Map.of(
                "deliveryId", processed.deliveryId,
                "status", processed.processingStatus.name(),
                "note", processed.processingNote == null ? "" : processed.processingNote
        ));
    }

    @PostMapping("/sonarqube")
    public ResponseEntity<Map<String, Object>> receiveSonarQubeWebhook(
            @RequestHeader(name = "X-SonarQube-Delivery", required = false) String deliveryId,
            @RequestHeader(name = "X-Sonar-Webhook-HMAC-SHA256", required = false) String hmacSignature,
            @RequestBody String rawBody) {
        CicdWebhookEvent processed = webhookService.processSonarQubeWebhook(deliveryId, hmacSignature, rawBody);
        return ResponseEntity.ok(Map.of(
                "deliveryId", processed.deliveryId,
                "status", processed.processingStatus.name(),
                "note", processed.processingNote == null ? "" : processed.processingNote
        ));
    }
}
