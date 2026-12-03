package com.neuroforge.nexus.email;

import com.neuroforge.nexus.domain.UserAccount;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class EmailService {
    private static final Logger logger = LoggerFactory.getLogger(EmailService.class);

    private final EmailDeliveryLogRepository deliveryLogs;
    private final EmailProvider emailProvider;
    private final TransactionTemplate requiresNewTx;
    private final EmailWebhookEventRepository webhookEvents;

    public EmailService(
            EmailDeliveryLogRepository deliveryLogs,
            EmailProvider emailProvider,
            PlatformTransactionManager transactionManager,
            EmailWebhookEventRepository webhookEvents) {
        this.deliveryLogs = deliveryLogs;
        this.emailProvider = emailProvider;
        this.webhookEvents = webhookEvents;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public EmailDeliveryLog sendAndTrack(
            UserAccount recipient,
            UserAccount actor,
            EmailType emailType,
            EmailTemplateService.EmailContent content,
            EmailDeliveryLog existingFailedLog) {
        EmailDeliveryLog log = requiresNewTx.execute(status -> {
            EmailDeliveryLog entry = existingFailedLog != null
                    ? deliveryLogs.findById(existingFailedLog.id).orElseGet(EmailDeliveryLog::new)
                    : new EmailDeliveryLog();
            entry.recipientUserId = recipient.id;
            entry.recipientEmail = recipient.email;
            entry.emailType = emailType;
            entry.deliveryStatus = EmailDeliveryStatus.PENDING;
            entry.attempts = entry.attempts + 1;
            entry.lastAttemptAt = LocalDateTime.now();
            entry.failureReason = null;
            entry.initiatedBy = actor != null ? actor.id : null;
            return deliveryLogs.save(entry);
        });

        try {
            String providerMessageId = emailProvider.sendHtmlEmail(
                    recipient.email, content.subject(), content.htmlBody(), content.plainTextBody());
            return requiresNewTx.execute(status -> {
                EmailDeliveryLog entry = deliveryLogs.findById(log.id).orElse(log);
                entry.deliveryStatus = EmailDeliveryStatus.ACCEPTED;
                entry.providerMessageId = providerMessageId;
                entry.sentAt = LocalDateTime.now();
                entry.failureReason = null;
                return deliveryLogs.save(entry);
            });
        } catch (RuntimeException exception) {
            String safeReason = sanitizeError(exception.getMessage());
            logger.warn("Email delivery failed for recipientUserId={}, emailType={}, logId={}: {}",
                    recipient.userId, emailType, log.id, safeReason);
            return requiresNewTx.execute(status -> {
                EmailDeliveryLog entry = deliveryLogs.findById(log.id).orElse(log);
                entry.deliveryStatus = EmailDeliveryStatus.FAILED;
                entry.failureReason = safeReason;
                return deliveryLogs.save(entry);
            });
        }
    }

    public List<EmailDeliveryLog> historyForUser(Long userId) {
        return deliveryLogs.findAllByRecipientUserIdOrderByIdDesc(userId);
    }

    public EmailDeliveryLog deliverClaimed(
            EmailDeliveryLog claimedLog, EmailTemplateService.EmailContent content) {
        try {
            String providerMessageId = emailProvider.sendHtmlEmail(
                    claimedLog.recipientEmail, content.subject(), content.htmlBody(), content.plainTextBody());
            return requiresNewTx.execute(status -> {
                EmailDeliveryLog entry = deliveryLogs.findById(claimedLog.id).orElse(claimedLog);
                entry.deliveryStatus = EmailDeliveryStatus.ACCEPTED;
                entry.providerMessageId = providerMessageId;
                entry.sentAt = LocalDateTime.now();
                entry.lockedAt = null;
                entry.failureReason = null;
                if (entry.emailType == EmailType.ADMIN_TRANSFER_INVITATION) {
                    entry.metadata = null;
                }
                return deliveryLogs.save(entry);
            });
        } catch (RuntimeException exception) {
            String safeReason = sanitizeError(exception.getMessage());
            logger.warn("Lifecycle email delivery failed for recipientUserId={}, emailType={}, logId={}: {}",
                    claimedLog.recipientUserId, claimedLog.emailType, claimedLog.id, safeReason);
            return requiresNewTx.execute(status -> {
                EmailDeliveryLog entry = deliveryLogs.findById(claimedLog.id).orElse(claimedLog);
                entry.deliveryStatus = EmailDeliveryStatus.FAILED;
                entry.lockedAt = null;
                entry.failureReason = safeReason;
                return deliveryLogs.save(entry);
            });
        }
    }

    public EmailDeliveryLog markClaimedFailed(EmailDeliveryLog claimedLog, String failureReason) {
        return requiresNewTx.execute(status -> {
            EmailDeliveryLog entry = deliveryLogs.findById(claimedLog.id).orElse(claimedLog);
            entry.deliveryStatus = EmailDeliveryStatus.FAILED;
            entry.lockedAt = null;
            entry.failureReason = sanitizeError(failureReason);
            return deliveryLogs.save(entry);
        });
    }

    public void recordProviderEvent(
            String eventKey, String providerMessageId, EmailDeliveryStatus status, String failureReason) {
        requiresNewTx.executeWithoutResult(transactionStatus -> {
                if (webhookEvents.insertIfAbsent(eventKey) == 0) {
                return;
            }
            deliveryLogs.findByProviderMessageId(providerMessageId).ifPresent(entry -> {
                    if (entry.deliveryStatus == EmailDeliveryStatus.DELIVERED
                            || entry.deliveryStatus == EmailDeliveryStatus.BOUNCED) {
                        return;
                    }
                    entry.deliveryStatus = status;
                    entry.failureReason = failureReason;
                    deliveryLogs.save(entry);
                });
        });
    }

    private static String sanitizeError(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Email provider rejected or failed to deliver the message";
        }
        String trimmed = raw.replaceAll("[\\r\\n]+", " ").trim();
        return trimmed.length() > 400 ? trimmed.substring(0, 400) : trimmed;
    }
}
