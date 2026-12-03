package com.neuroforge.nexus.service;

import com.neuroforge.nexus.domain.DeactivationOutbox;
import com.neuroforge.nexus.repository.DeactivationOutboxRepository;
import java.time.LocalDateTime;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

@Component
public class DeactivationWorker {
    private static final Logger logger = LoggerFactory.getLogger(DeactivationWorker.class);
    private final DeactivationOutboxRepository outbox;
    private final KeycloakAdminClient keycloak;
    private final long retryCooldownMinutes;
    private final long claimTimeoutMinutes;
    private final TransactionTemplate transactions;

    public DeactivationWorker(
            DeactivationOutboxRepository outbox,
            KeycloakAdminClient keycloak,
            @Value("${deactivation.retry-cooldown-minutes:60}") long retryCooldownMinutes,
            @Value("${deactivation.claim-timeout-minutes:15}") long claimTimeoutMinutes,
            PlatformTransactionManager transactionManager) {
        this.outbox = outbox;
        this.keycloak = keycloak;
        this.retryCooldownMinutes = retryCooldownMinutes;
        this.claimTimeoutMinutes = claimTimeoutMinutes;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${deactivation.poll-interval-ms:30000}")
    public void processPendingDeactivations() {
        LocalDateTime now = LocalDateTime.now();
        transactions.executeWithoutResult(status ->
                outbox.releaseStaleClaims(now.minusMinutes(claimTimeoutMinutes)));
        for (DeactivationOutbox candidate : outbox.findTop20ByStatusAndNextAttemptAtBeforeOrderByNextAttemptAtAsc(
                "PENDING", now)) {
            String worker = UUID.randomUUID().toString();
            int claimed = transactions.execute(status -> outbox.claimPending(candidate.id, worker, now));
            if (claimed == 0) {
                continue;
            }
            DeactivationOutbox event = outbox.findById(candidate.id).orElseThrow();
            transactions.executeWithoutResult(status -> process(event));
        }
    }

    void process(DeactivationOutbox event) {
        try {
            keycloak.deactivateUser(event.keycloakSubject);
            event.status = "COMPLETED";
            event.lastError = null;
            event.lockedBy = null;
            event.lockedAt = null;
            outbox.save(event);
        } catch (RestClientException | IllegalStateException exception) {
            event.lastError = exception.getMessage();
            event.lockedBy = null;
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
