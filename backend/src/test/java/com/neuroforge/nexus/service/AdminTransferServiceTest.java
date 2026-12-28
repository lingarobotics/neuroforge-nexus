package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.domain.AdminTransferRequest;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.InitialAdminRegistration;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.api.ApiModels.AdminTransferRegistrationRequest;
import com.neuroforge.nexus.email.EmailDeliveryLog;
import com.neuroforge.nexus.email.EmailDeliveryLogRepository;
import com.neuroforge.nexus.email.EmailType;
import com.neuroforge.nexus.repository.AdminTransferRequestRepository;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.InitialAdminRegistrationRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

class AdminTransferServiceTest {
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);

    private final AdminTransferRequestRepository requests =
            org.mockito.Mockito.mock(AdminTransferRequestRepository.class);
    private final InitialAdminRegistrationRepository adminLock =
            org.mockito.Mockito.mock(InitialAdminRegistrationRepository.class);
    private final UserRepository users =
            org.mockito.Mockito.mock(UserRepository.class);
    private final EmailDeliveryLogRepository emails =
            org.mockito.Mockito.mock(EmailDeliveryLogRepository.class);
    private final AuditLogRepository auditLogs =
            org.mockito.Mockito.mock(AuditLogRepository.class);
    private final IdentityService identity =
            org.mockito.Mockito.mock(IdentityService.class);
    private final KeycloakAdminClient keycloak =
            org.mockito.Mockito.mock(KeycloakAdminClient.class);
    private final AdminTransferTokenCipher tokenCipher =
            new AdminTransferTokenCipher(Base64.getEncoder().encodeToString(new byte[32]));
    private final AdminTransferService service = new AdminTransferService(
            requests, adminLock, users, emails, auditLogs, identity, keycloak, tokenCipher,
            CLOCK, "http://localhost:4200", "neuroforge-client");

    @Test
    void requestingTransferQueuesAnInvitationWithoutChangingCurrentAdminAccess() {
        UserAccount admin = account(1L, "ADMIN-00001", "current@example.test", AppRole.ADMIN);
        when(adminLock.lockSingleton()).thenReturn(Optional.of(new InitialAdminRegistration()));
        when(users.findByUserIdForUpdate(admin.userId)).thenReturn(Optional.of(admin));
        when(requests.findFirstByStatusOrderByCreatedAtDesc("PENDING"))
                .thenReturn(Optional.empty());
        when(requests.saveAndFlush(any(AdminTransferRequest.class))).thenAnswer(invocation -> {
            AdminTransferRequest saved = invocation.getArgument(0);
            saved.id = 7L;
            return saved;
        });

        var result = service.requestTransfer(admin, "new-admin@example.test");

        assertEquals("PENDING", result.status());
        assertEquals(AppRole.ADMIN, admin.role);
        assertEquals(EmploymentStatus.ACTIVE, admin.employmentStatus);

        ArgumentCaptor<EmailDeliveryLog> email =
                ArgumentCaptor.forClass(EmailDeliveryLog.class);
        verify(emails).save(email.capture());
        assertNull(email.getValue().recipientUserId);
        assertEquals(EmailType.ADMIN_TRANSFER_INVITATION, email.getValue().emailType);

        String encryptedUrl =
                (String) email.getValue().metadata.get("encryptedRegistrationUrl");
        assertFalse(encryptedUrl.contains("transferToken="));
        assertEquals(
                "http://localhost:4200/register-admin?transferToken=",
                tokenCipher.decrypt(encryptedUrl).substring(
                        0,
                        "http://localhost:4200/register-admin?transferToken=".length()));

        verify(keycloak, never()).createTransferUser(any(), any(), anyLong());
    }

    @Test
    void transferRegistrationResendsOnlyTheMatchingPendingIdentitySetupEmail() {
        String rawToken = "A".repeat(43);
        AdminTransferRequest transfer = new AdminTransferRequest();
        transfer.id = 12L;
        transfer.recipientEmail = "new-admin@example.test";
        transfer.status = "PENDING";
        transfer.expiresAt = LocalDateTime.now(CLOCK).plusHours(1);
        when(requests.findByTokenHash(any())).thenReturn(Optional.of(transfer));
        when(keycloak.createTransferUser("New Administrator", transfer.recipientEmail, transfer.id))
                .thenThrow(new HttpClientErrorException(HttpStatus.CONFLICT));
        when(keycloak.findPendingTransferUser(transfer.recipientEmail, transfer.id))
                .thenReturn(Optional.of("pending-subject"));

        service.registerRecipient(new AdminTransferRegistrationRequest(
                rawToken, "New Administrator", transfer.recipientEmail));

        verify(keycloak).sendExecuteActionsEmail(
                "pending-subject",
                java.util.List.of("UPDATE_PASSWORD"),
                60 * 60,
                "neuroforge-client",
                "http://localhost:4200/register-admin?transferToken=" + rawToken);
    }

    @Test
    void transferRegistrationRejectsWrongEmailBeforeCreatingIdentity() {
        AdminTransferRequest transfer = new AdminTransferRequest();
        transfer.id = 12L;
        transfer.recipientEmail = "invited@example.test";
        transfer.status = "PENDING";
        transfer.expiresAt = LocalDateTime.now(CLOCK).plusHours(1);
        when(requests.findByTokenHash(any())).thenReturn(Optional.of(transfer));

        org.junit.jupiter.api.Assertions.assertThrows(
                ResponseStatusException.class,
                () -> service.registerRecipient(new AdminTransferRegistrationRequest(
                        "A".repeat(43), "New Administrator", "other@example.test")));

        verify(keycloak, never()).createTransferUser(any(), any(), anyLong());
        verify(keycloak, never()).sendExecuteActionsEmail(any(), any(), anyInt(), any(), any());
    }

    @Test
    void transferRegistrationRejectsInvitationAtExpiryBoundary() {
        AdminTransferRequest transfer = new AdminTransferRequest();
        transfer.recipientEmail = "invited@example.test";
        transfer.status = "PENDING";
        transfer.expiresAt = LocalDateTime.now(CLOCK);
        when(requests.findByTokenHash(any())).thenReturn(Optional.of(transfer));

        org.junit.jupiter.api.Assertions.assertThrows(ResponseStatusException.class,
                () -> service.registerRecipient(new AdminTransferRegistrationRequest(
                        "A".repeat(43), "New Administrator", transfer.recipientEmail)));
        verify(keycloak, never()).createTransferUser(any(), any(), anyLong());
    }

    @Test
    void completionMovesBothRolesAndAssignsImmutableIdsWithinOneTransfer() {
        UserAccount outgoingAdmin =
                account(1L, "ADMIN", "current@example.test", AppRole.ADMIN);
        UserAccount recipient =
                account(2L, "EMPLOYEE_0001", "new-admin@example.test", AppRole.DEVELOPER);
        recipient.keycloakSubject = "recipient-subject";

        AdminTransferRequest transfer = new AdminTransferRequest();
        transfer.id = 12L;
        transfer.tokenHash = "stored-hash";
        transfer.recipientEmail = recipient.email;
        transfer.initiatedBy = outgoingAdmin;
        transfer.expiresAt = LocalDateTime.now(CLOCK).plusHours(1);

        when(adminLock.lockSingleton()).thenReturn(Optional.of(new InitialAdminRegistration()));

        when(requests.findByTokenHashWithInitiatedByForUpdate(any()))
                .thenReturn(Optional.of(transfer));

        when(users.findByIdForUpdate(outgoingAdmin.id))
                .thenReturn(Optional.of(outgoingAdmin));

        when(users.findByKeycloakSubjectForUpdate(recipient.keycloakSubject))
                .thenReturn(Optional.of(recipient));

        when(identity.nextEmployeeApplicationId()).thenReturn("EMPLOYEE_0002");

        when(users.saveAndFlush(any(UserAccount.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(requests.save(any(AdminTransferRequest.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(emails.save(any(EmailDeliveryLog.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Jwt recipientToken = Jwt.withTokenValue("signed-test-token")
                .header("alg", "RS256")
                .subject(recipient.keycloakSubject)
                .claim("email", recipient.email)
                .issuedAt(Instant.now(CLOCK))
                .expiresAt(Instant.now(CLOCK).plusSeconds(60))
                .build();

        service.completeTransfer("invitation-token", recipientToken);

        assertEquals(AppRole.DEVELOPER, outgoingAdmin.role);
        assertEquals("EMPLOYEE_0002", outgoingAdmin.userId);
        assertEquals(EmploymentStatus.ACTIVE, outgoingAdmin.employmentStatus);

        assertEquals(AppRole.ADMIN, recipient.role);
        assertEquals("ADMIN", recipient.userId);
        assertEquals(EmploymentStatus.ACTIVE, recipient.employmentStatus);

        assertEquals("COMPLETED", transfer.status);
        assertEquals(recipient, transfer.recipient);

        ArgumentCaptor<EmailDeliveryLog> queuedEmails =
                ArgumentCaptor.forClass(EmailDeliveryLog.class);

        verify(emails, org.mockito.Mockito.times(2)).save(queuedEmails.capture());

        assertEquals(
                EmailType.ADMIN_ACCESS_TRANSFERRED,
                queuedEmails.getAllValues().get(0).emailType);

        assertEquals(
                EmailType.ADMIN_ACCESS_TRANSFERRED,
                queuedEmails.getAllValues().get(1).emailType);

        verify(adminLock).lockSingleton();

        verify(requests).findByTokenHashWithInitiatedByForUpdate(
                org.mockito.ArgumentMatchers.anyString());
    }

    private static UserAccount account(Long id, String userId, String email, AppRole role) {
        UserAccount account = new UserAccount();
        account.id = id;
        account.userId = userId;
        account.email = email;
        account.name = userId;
        account.role = role;
        account.employmentStatus = EmploymentStatus.ACTIVE;
        return account;
    }
}
