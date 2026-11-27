package com.neuroforge.nexus.service;

import com.neuroforge.nexus.domain.DeactivationOutbox;
import com.neuroforge.nexus.repository.DeactivationOutboxRepository;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

@Component
public class DeactivationWorker {
    private static final Logger logger = LoggerFactory.getLogger(DeactivationWorker.class);
    private final DeactivationOutboxRepository outbox;
    private final KeycloakAdminClient keycloak;
    private final long retryCooldownMinutes;

    public DeactivationWorker(
            DeactivationOutboxRepository outbox,
            KeycloakAdminClient keycloak,
            @Value("${deactivation.retry-cooldown-minutes:60}") long retryCooldownMinutes) {
        this.outbox = outbox;
        this.keycloak = keycloak;
        this.retryCooldownMinutes = retryCooldownMinutes;
    }

    @Scheduled(fixedDelayString = "${deactivation.poll-interval-ms:30000}")
    public void processPendingDeactivations() {
        for (DeactivationOutbox event : outbox.findTop20ByStatusAndNextAttemptAtBeforeOrderByNextAttemptAtAsc(
                "PENDING", LocalDateTime.now())) {
            process(event);
        }
    }

    @Transactional
    void process(DeactivationOutbox event) {
        event.attempts++;
        event.lastAttemptAt = LocalDateTime.now();
        try {
            keycloak.deactivateUser(event.keycloakSubject);
            event.status = "COMPLETED";
            event.lastError = null;
            event.lockedAt = null;
            outbox.save(event);
        } catch (RestClientException exception) {
            event.lastError = exception.getMessage();
            event.lockedAt = null;
            if (event.attempts >= event.maxAttempts) {
                event.status = "FAILED";
                logger.error("Keycloak deactivation exhausted retries for outbox event {}", event.id, exception);
            } else {
                event.nextAttemptAt = LocalDateTime.now().plusMinutes(retryCooldownMinutes);
                logger.warn("Keycloak deactivation failed for outbox event {}; retrying later", event.id, exception);
            }
            outbox.save(event);
        }
    }
}
