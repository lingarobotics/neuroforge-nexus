package com.neuroforge.nexus.email;

import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.UserRepository;
import com.neuroforge.nexus.service.AdminTransferTokenCipher;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class LifecycleEmailWorker {
    private static final List<EmailType> LIFECYCLE_TYPES = List.of(
            EmailType.EMPLOYMENT_NOTICE_NOTIFICATION,
            EmailType.EMPLOYMENT_TERMINATION_NOTIFICATION,
            EmailType.ROLE_CHANGE_NOTIFICATION,
            EmailType.ADMIN_TRANSFER_INVITATION,
            EmailType.ADMIN_ACCESS_TRANSFERRED);

    private final EmailDeliveryLogRepository logs;
    private final UserRepository users;
    private final EmailService emailService;
    private final EmailTemplateService templates;
    private final AdminTransferTokenCipher tokenCipher;
    private final Clock clock;
    private final long claimTimeoutMinutes;
    private final long retryCooldownMinutes;
    private final TransactionTemplate transactions;

    public LifecycleEmailWorker(
            EmailDeliveryLogRepository logs,
            UserRepository users,
            EmailService emailService,
            EmailTemplateService templates,
            AdminTransferTokenCipher tokenCipher,
            Clock clock,
            @Value("${email.outbox.claim-timeout-minutes:15}") long claimTimeoutMinutes,
            @Value("${email.outbox.retry-cooldown-minutes:60}") long retryCooldownMinutes,
            PlatformTransactionManager transactionManager) {
        this.logs = logs;
        this.users = users;
        this.emailService = emailService;
        this.templates = templates;
        this.tokenCipher = tokenCipher;
        this.clock = clock;
        this.claimTimeoutMinutes = claimTimeoutMinutes;
        this.retryCooldownMinutes = retryCooldownMinutes;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${email.outbox.poll-interval-ms:30000}")
    public void processPendingLifecycleEmails() {
        LocalDateTime now = LocalDateTime.now(clock);
        transactions.executeWithoutResult(status -> logs.releaseStaleClaims(
                EmailDeliveryStatus.PROCESSING,
                EmailDeliveryStatus.PENDING,
                now.minusMinutes(claimTimeoutMinutes)));
        transactions.executeWithoutResult(status -> logs.retryEligibleFailures(
                EmailDeliveryStatus.FAILED,
                EmailDeliveryStatus.PENDING,
                LIFECYCLE_TYPES,
                now.minusMinutes(retryCooldownMinutes)));
        for (EmailDeliveryLog candidate : logs.findTop20ByDeliveryStatusAndEmailTypeInOrderByCreatedAtAsc(
                EmailDeliveryStatus.PENDING, LIFECYCLE_TYPES)) {
            int claimCount = transactions.execute(status ->
                    logs.claimPending(candidate.id, EmailDeliveryStatus.PENDING, EmailDeliveryStatus.PROCESSING));
            if (claimCount == 0) {
                continue;
            }
            EmailDeliveryLog claimed = logs.findById(candidate.id).orElseThrow();
            UserAccount recipient = claimed.recipientUserId == null
                    ? null
                    : users.findById(claimed.recipientUserId)
                            .orElseThrow(() -> new IllegalStateException(
                                    "Lifecycle email recipient no longer exists for delivery log " + claimed.id));
            EmailTemplateService.EmailContent content = buildContent(claimed, recipient);
            emailService.deliverClaimed(claimed, content);
        }
    }

    private EmailTemplateService.EmailContent buildContent(EmailDeliveryLog log, UserAccount recipient) {
        return switch (log.emailType) {
            case EMPLOYMENT_NOTICE_NOTIFICATION -> templates.buildNoticePeriodEmail(recipient.name);
            case EMPLOYMENT_TERMINATION_NOTIFICATION -> templates.buildTerminationEmail(recipient.name);
            case ROLE_CHANGE_NOTIFICATION, ADMIN_ACCESS_TRANSFERRED -> templates.buildRoleChangeEmail(
                    recipient.name,
                    metadata(log, "previousRole"),
                    metadata(log, "newRole"),
                    metadata(log, "effectiveAt"),
                    log.emailType == EmailType.ADMIN_ACCESS_TRANSFERRED);
            case ADMIN_TRANSFER_INVITATION -> templates.buildAdminTransferInvitationEmail(
                    tokenCipher.decrypt(metadata(log, "encryptedRegistrationUrl")));
            default -> throw new IllegalStateException("Unsupported lifecycle email type " + log.emailType);
        };
    }

    private static String metadata(EmailDeliveryLog log, String key) {
        Object value = log.metadata == null ? null : log.metadata.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalStateException(
                    "Lifecycle email " + log.id + " is missing required template metadata: " + key);
        }
        return text;
    }
}
