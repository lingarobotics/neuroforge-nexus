package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.api.ApiModels.ProvisionEmployeeRequest;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.email.EmailDeliveryLog;
import com.neuroforge.nexus.email.EmailDeliveryLogRepository;
import com.neuroforge.nexus.email.EmailDeliveryStatus;
import com.neuroforge.nexus.email.EmailType;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.DeactivationOutboxRepository;
import com.neuroforge.nexus.repository.InitialAdminRegistrationRepository;
import com.neuroforge.nexus.repository.ProjectMembershipRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.client.RestClientException;

class EmployeeServicePasswordSetupTest {
    private final UserRepository users = mock(UserRepository.class);
    private final DeactivationOutboxRepository outbox = mock(DeactivationOutboxRepository.class);
    private final ProjectMembershipRepository memberships = mock(ProjectMembershipRepository.class);
    private final EmailDeliveryLogRepository emailLogs = mock(EmailDeliveryLogRepository.class);
    private final AuditLogRepository auditLogs = mock(AuditLogRepository.class);
    private final InitialAdminRegistrationRepository adminLock = mock(InitialAdminRegistrationRepository.class);
    private final IdentityService identity = mock(IdentityService.class);
    private final KeycloakAdminClient keycloak = mock(KeycloakAdminClient.class);
    private final PlatformTransactionManager transactionManager = new PlatformTransactionManager() {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {}

        @Override
        public void rollback(TransactionStatus status) {}
    };
    private final EmployeeService service = new EmployeeService(
            users,
            outbox,
            memberships,
            emailLogs,
            auditLogs,
            adminLock,
            identity,
            keycloak,
            transactionManager,
            5,
            60,
            new NoticePeriodPolicy(
                    Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC), 90, "UTC"),
            "neuroforge-client",
            "http://localhost:4200");

    @Test
    void provisioningCreatesNoPasswordAndWaitsForExplicitAdminSetupRequest() {
        UserAccount admin = account(1L, "ADMIN", "admin@example.test", AppRole.ADMIN);
        when(users.findByEmailIgnoreCase("new@example.test")).thenReturn(Optional.empty());
        when(identity.nextEmployeeApplicationId()).thenReturn("EMPLOYEE_0001");
        when(keycloak.createUser("New Developer", "new@example.test", "EMPLOYEE_0001"))
                .thenReturn("new-subject");
        when(users.saveAndFlush(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.provision(
                admin,
                new ProvisionEmployeeRequest("New Developer", "new@example.test", AppRole.DEVELOPER, true));

        assertEquals(CredentialStatus.PENDING_APPROVAL, result.credentialStatus());
        verify(keycloak).createUser("New Developer", "new@example.test", "EMPLOYEE_0001");
        verify(keycloak, never()).sendExecuteActionsEmail(
                anyString(), anyList(), anyInt(), anyString(), anyString());
        verify(emailLogs, never()).save(any(EmailDeliveryLog.class));
    }

    @Test
    void administratorCredentialDeliverySendsKeycloakSetupActionAndTracksResult() {
        UserAccount admin = account(1L, "ADMIN", "admin@example.test", AppRole.ADMIN);
        UserAccount employee = account(2L, "EMPLOYEE_0001", "employee@example.test", AppRole.DEVELOPER);
        employee.keycloakSubject = "employee-subject";
        employee.credentialStatus = CredentialStatus.PENDING_APPROVAL;
        when(users.findByUserId(employee.userId)).thenReturn(Optional.of(employee));
        when(users.save(employee)).thenReturn(employee);
        EmailDeliveryLog log = prepareDeliveryLog(employee);

        var response = service.sendCredentials(admin, employee.userId);

        assertEquals(CredentialStatus.DELIVERED, response.employee().credentialStatus());
        assertEquals(EmailDeliveryStatus.ACCEPTED, response.delivery().deliveryStatus());
        verify(keycloak).sendExecuteActionsEmail(
                "employee-subject",
                List.of("UPDATE_PASSWORD"),
                24 * 60 * 60,
                "neuroforge-client",
                "http://localhost:4200/login");
        verify(emailLogs).save(log);
    }

    @Test
    void failedKeycloakSetupRequestRemainsRetryableWithoutChangingAnyPassword() {
        UserAccount admin = account(1L, "ADMIN", "admin@example.test", AppRole.ADMIN);
        UserAccount employee = account(2L, "EMPLOYEE_0001", "employee@example.test", AppRole.DEVELOPER);
        employee.keycloakSubject = "employee-subject";
        employee.credentialStatus = CredentialStatus.PENDING_APPROVAL;
        when(users.findByUserId(employee.userId)).thenReturn(Optional.of(employee));
        when(users.save(employee)).thenReturn(employee);
        EmailDeliveryLog log = prepareDeliveryLog(employee);
        org.mockito.Mockito.doThrow(new RestClientException("Keycloak unavailable"))
                .when(keycloak)
                .sendExecuteActionsEmail(anyString(), anyList(), anyInt(), anyString(), anyString());

        var response = service.sendCredentials(admin, employee.userId);

        assertEquals(CredentialStatus.FAILED, response.employee().credentialStatus());
        assertEquals(EmailDeliveryStatus.FAILED, response.delivery().deliveryStatus());
        assertEquals("Keycloak password setup email request failed", response.delivery().failureReason());
        assertEquals("Keycloak password setup email request failed", log.failureReason);
    }

    private EmailDeliveryLog prepareDeliveryLog(UserAccount employee) {
        EmailDeliveryLog log = new EmailDeliveryLog();
        log.recipientUserId = employee.id;
        log.recipientEmail = employee.email;
        log.emailType = EmailType.CREDENTIAL_DELIVERY;
        when(emailLogs.save(any(EmailDeliveryLog.class))).thenAnswer(invocation -> {
            EmailDeliveryLog saved = invocation.getArgument(0);
            saved.id = 31L;
            return saved;
        });
        when(emailLogs.findById(31L)).thenReturn(Optional.of(log));
        when(emailLogs.findTopByRecipientUserIdOrderByIdDesc(employee.id)).thenReturn(Optional.of(log));
        return log;
    }

    private static UserAccount account(Long id, String userId, String email, AppRole role) {
        UserAccount account = new UserAccount();
        account.id = id;
        account.userId = userId;
        account.name = userId;
        account.email = email;
        account.role = role;
        account.employmentStatus = EmploymentStatus.ACTIVE;
        return account;
    }
}
