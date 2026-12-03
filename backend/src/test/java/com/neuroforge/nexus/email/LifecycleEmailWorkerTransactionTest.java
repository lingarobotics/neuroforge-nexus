package com.neuroforge.nexus.email;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.UserRepository;
import com.neuroforge.nexus.service.AdminTransferTokenCipher;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=PUBLIC",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.url=jdbc:h2:mem:lifecycle-email-worker;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class LifecycleEmailWorkerTransactionTest {
    private static final long RECIPIENT_ID = 42L;

    @Autowired
    private EmailDeliveryLogRepository logs;

    @Autowired
    private EmailWebhookEventRepository webhookEvents;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final UserRepository users = mock(UserRepository.class);
    private final EmailProvider provider = mock(EmailProvider.class);
    private final AdminTransferTokenCipher tokenCipher =
            new AdminTransferTokenCipher(Base64.getEncoder().encodeToString(new byte[32]));

    private EmailService emailService;
    private EmailTemplateService templates;
    private UserAccount recipient;

    @BeforeEach
    void setUp() {
        logs.deleteAll();
        emailService = new EmailService(logs, provider, transactionManager, webhookEvents);
        templates = new EmailTemplateService("http://localhost:4200");

        recipient = new UserAccount();
        recipient.id = RECIPIENT_ID;
        recipient.name = "Example Employee";
        recipient.email = "employee@example.com";
        when(users.findById(RECIPIENT_ID)).thenReturn(Optional.of(recipient));
        when(provider.sendHtmlEmail(anyString(), anyString(), anyString(), anyString()))
                .thenAnswer(invocation -> {
                    assertFalse(TransactionSynchronizationManager.isActualTransactionActive(),
                            "Brevo must not be called while a database transaction is active");
                    return "brevo-test-message";
                });
    }

    @Test
    void releasesStaleClaimsAndSendsOutsideTheDatabaseTransaction() {
        EmailDeliveryLog stale = newLog(EmailDeliveryStatus.PROCESSING);
        stale.lockedAt = LocalDateTime.now().minusMinutes(16);
        stale = logs.saveAndFlush(stale);

        worker(Clock.systemDefaultZone()).processPendingLifecycleEmails();

        EmailDeliveryLog delivered = logs.findById(stale.id).orElseThrow();
        assertEquals(EmailDeliveryStatus.ACCEPTED, delivered.deliveryStatus);
        assertEquals(2, delivered.attempts);
        assertNull(delivered.lockedAt);
        verify(provider).sendHtmlEmail(
                "employee@example.com",
                "Employment Status Update - Notice Period",
                templates.buildNoticePeriodEmail(recipient.name).htmlBody(),
                templates.buildNoticePeriodEmail(recipient.name).plainTextBody());
    }

    @Test
    void retriesEligibleFailuresAndRecordsBrevoAcceptance() {
        EmailDeliveryLog failed = logs.saveAndFlush(newLog(EmailDeliveryStatus.FAILED));
        jdbcTemplate.update(
                "update email_delivery_logs set updated_at = ? where id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusHours(2)),
                failed.id);

        worker(Clock.systemDefaultZone()).processPendingLifecycleEmails();

        EmailDeliveryLog delivered = logs.findById(failed.id).orElseThrow();
        assertEquals(EmailDeliveryStatus.ACCEPTED, delivered.deliveryStatus);
        assertEquals(2, delivered.attempts);
        assertEquals("brevo-test-message", delivered.providerMessageId);
        verify(provider).sendHtmlEmail(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void conditionalClaimAllowsOnlyOneWorkerToClaimTheMessage() {
        EmailDeliveryLog pending = logs.saveAndFlush(newLog(EmailDeliveryStatus.PENDING));
        TransactionTemplate transactions = new TransactionTemplate(transactionManager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        int firstClaim = transactions.execute(status ->
                logs.claimPending(pending.id, EmailDeliveryStatus.PENDING, EmailDeliveryStatus.PROCESSING));
        int secondClaim = transactions.execute(status ->
                logs.claimPending(pending.id, EmailDeliveryStatus.PENDING, EmailDeliveryStatus.PROCESSING));

        EmailDeliveryLog claimed = logs.findById(pending.id).orElseThrow();
        assertEquals(1, firstClaim);
        assertEquals(0, secondClaim);
        assertEquals(EmailDeliveryStatus.PROCESSING, claimed.deliveryStatus);
        assertEquals(2, claimed.attempts);
    }

    @Test
    void deliversRoleChangeNotificationFromDurableTemplateMetadata() {
        EmailDeliveryLog roleChange = newLog(EmailDeliveryStatus.PENDING);
        roleChange.emailType = EmailType.ROLE_CHANGE_NOTIFICATION;
        roleChange.metadata = Map.of(
                "previousRole", "DEVELOPER",
                "newRole", "TESTER",
                "effectiveAt", "2026-12-02T10:00:00");
        logs.saveAndFlush(roleChange);

        worker(Clock.systemDefaultZone()).processPendingLifecycleEmails();

        verify(provider).sendHtmlEmail(
                eq("employee@example.com"),
                eq("NeuroForge Nexus - Role Updated"),
                org.mockito.ArgumentMatchers.contains("DEVELOPER"),
                org.mockito.ArgumentMatchers.contains("Sign out and sign in again"));
    }

    @Test
    void sendsTransferInvitationToAnEmailWithoutAnEmployeeAccount() {
        EmailDeliveryLog invitation = newLog(EmailDeliveryStatus.PENDING);
        invitation.recipientUserId = null;
        invitation.recipientEmail = "new-admin@example.com";
        invitation.emailType = EmailType.ADMIN_TRANSFER_INVITATION;
        invitation.metadata = Map.of("encryptedRegistrationUrl",
                tokenCipher.encrypt("https://nexus.example/register-admin?transferToken=token"));
        logs.saveAndFlush(invitation);

        worker(Clock.systemDefaultZone()).processPendingLifecycleEmails();

        verify(provider).sendHtmlEmail(
                eq("new-admin@example.com"),
                eq("NeuroForge Nexus - Administrator Access Invitation"),
                org.mockito.ArgumentMatchers.contains("registration"),
                org.mockito.ArgumentMatchers.contains("transferToken=token"));
        assertNull(logs.findById(invitation.id).orElseThrow().metadata);
    }

    @Test
    void transferInvitationFailureIsRecordedAndRetriedWithoutChangingTransferState() {
        EmailDeliveryLog invitation = newLog(EmailDeliveryStatus.PENDING);
        invitation.recipientUserId = null;
        invitation.recipientEmail = "new-admin@example.com";
        invitation.emailType = EmailType.ADMIN_TRANSFER_INVITATION;
        invitation.metadata = Map.of("encryptedRegistrationUrl",
                tokenCipher.encrypt("https://nexus.example/register-admin?transferToken=token"));
        invitation = logs.saveAndFlush(invitation);
        doThrow(new IllegalStateException("temporary mail outage"))
                .when(provider).sendHtmlEmail(anyString(), anyString(), anyString(), anyString());

        worker(Clock.systemDefaultZone()).processPendingLifecycleEmails();

        EmailDeliveryLog failed = logs.findById(invitation.id).orElseThrow();
        assertEquals(EmailDeliveryStatus.FAILED, failed.deliveryStatus);
        assertEquals(invitation.metadata, failed.metadata);
        jdbcTemplate.update(
                "update email_delivery_logs set updated_at = ? where id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusHours(2)),
                failed.id);
        doReturn("retry-message").when(provider)
                .sendHtmlEmail(anyString(), anyString(), anyString(), anyString());

        worker(Clock.systemDefaultZone()).processPendingLifecycleEmails();

        EmailDeliveryLog retried = logs.findById(invitation.id).orElseThrow();
        assertEquals(EmailDeliveryStatus.ACCEPTED, retried.deliveryStatus);
        assertEquals("retry-message", retried.providerMessageId);
        assertNull(retried.metadata);
    }

    private LifecycleEmailWorker worker(Clock clock) {
        return new LifecycleEmailWorker(
                logs, users, emailService, templates, tokenCipher, clock, 15, 60, transactionManager);
    }

    private static EmailDeliveryLog newLog(EmailDeliveryStatus status) {
        EmailDeliveryLog log = new EmailDeliveryLog();
        log.recipientUserId = RECIPIENT_ID;
        log.recipientEmail = "employee@example.com";
        log.emailType = EmailType.EMPLOYMENT_NOTICE_NOTIFICATION;
        log.deliveryStatus = status;
        log.attempts = 1;
        log.maxAttempts = 5;
        log.eventKey = "test-lifecycle-event-" + status + "-" + System.nanoTime();
        log.failureReason = status == EmailDeliveryStatus.FAILED ? "temporary provider error" : null;
        return log;
    }
}
