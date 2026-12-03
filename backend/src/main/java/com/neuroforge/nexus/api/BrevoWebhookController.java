package com.neuroforge.nexus.api;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.neuroforge.nexus.email.EmailDeliveryStatus;
import com.neuroforge.nexus.email.EmailService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/webhooks/brevo")
public class BrevoWebhookController {
    private final EmailService emailService;
    private final String webhookSecret;

    public BrevoWebhookController(
            EmailService emailService,
            @Value("${brevo.webhook-secret:}") String webhookSecret) {
        this.emailService = emailService;
        this.webhookSecret = webhookSecret;
    }

    @PostMapping
    public void receive(
            @RequestHeader(name = "X-Brevo-Webhook-Key", required = false) String suppliedSecret,
            @RequestBody BrevoEvent event) {
        if (webhookSecret.isBlank()
                || suppliedSecret == null
                || !MessageDigest.isEqual(
                        webhookSecret.getBytes(StandardCharsets.UTF_8),
                        suppliedSecret.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid webhook authentication");
        }
        if (event.messageId() == null || event.messageId().isBlank()
                || event.event() == null || event.event().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Webhook event is incomplete");
        }
        EmailDeliveryStatus status = switch (event.event().toLowerCase()) {
            case "delivered" -> EmailDeliveryStatus.DELIVERED;
            case "hardbounce", "softbounce", "blocked", "error" -> EmailDeliveryStatus.BOUNCED;
            default -> null;
        };
        if (status == null) {
            return;
        }
        String timestamp = event.date() == null ? "" : event.date();
        String eventKey = sha256(event.messageId() + "|" + event.event() + "|" + timestamp);
        emailService.recordProviderEvent(eventKey, event.messageId(), status, event.reason());
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public record BrevoEvent(
            @JsonAlias({"message-id", "messageId"}) String messageId,
            String event,
            String date,
            String reason) {
    }
}
