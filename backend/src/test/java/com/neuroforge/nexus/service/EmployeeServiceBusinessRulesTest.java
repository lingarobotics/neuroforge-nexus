package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.api.ApiModels.ChangeRoleRequest;
import com.neuroforge.nexus.api.ApiModels.NoticePeriodRequest;
import com.neuroforge.nexus.api.ApiModels.ProvisionEmployeeRequest;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.InitialAdminRegistration;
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
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

class EmployeeServiceBusinessRulesTest {
    private final UserRepository users = mock(UserRepository.class);
    private final DeactivationOutboxRepository outbox = mock(DeactivationOutboxRepository.class);
    private final ProjectMembershipRepository memberships = mock(ProjectMembershipRepository.class);
    private final EmailDeliveryLogRepository emails = mock(EmailDeliveryLogRepository.class);
    private final AuditLogRepository auditLogs = mock(AuditLogRepository.class);
    private final InitialAdminRegistrationRepository adminLock = mock(InitialAdminRegistrationRepository.class);
    private final IdentityService identity = mock(IdentityService.class);
    private final KeycloakAdminClient keycloak = mock(KeycloakAdminClient.class);
    private final EmployeeService service = new EmployeeService(
            users, outbox, memberships, emails, auditLogs, adminLock, identity, keycloak,
            mock(PlatformTransactionManager.class), 5, 60,
            new NoticePeriodPolicy(Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC),
                    90, "Asia/Kolkata"),
            "neuroforge-client", "http://localhost:4200");

    @Test
    void administratorCannotEnterNoticePeriod() {
        UserAccount admin = account(1L, "ADMIN-00001", AppRole.ADMIN);
        when(users.findByUserIdForUpdate(admin.userId)).thenReturn(Optional.of(admin));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.initiateNoticePeriod(admin, admin.userId, new NoticePeriodRequest("Resigning")));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(EmploymentStatus.ACTIVE, admin.employmentStatus);
    }

    @Test
    void administratorCannotTerminateTheirOwnEmployment() {
        UserAccount admin = account(1L, "ADMIN-00001", AppRole.ADMIN);
        org.springframework.transaction.PlatformTransactionManager transactionManager =
                mock(org.springframework.transaction.PlatformTransactionManager.class);
        org.springframework.transaction.TransactionStatus transactionStatus =
                mock(org.springframework.transaction.TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        EmployeeService serviceWithTransactions = new EmployeeService(
                users, outbox, memberships, emails, auditLogs, adminLock, identity, keycloak,
                transactionManager, 5, 60,
                new NoticePeriodPolicy(Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC),
                        90, "Asia/Kolkata"),
                "neuroforge-client", "http://localhost:4200");
        when(users.findByUserIdForUpdate(admin.userId)).thenReturn(Optional.of(admin));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> serviceWithTransactions.terminateEmployee(
                        admin, admin.userId,
                        new com.neuroforge.nexus.api.ApiModels.TerminateEmployeeRequest("Self termination", null)));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(EmploymentStatus.ACTIVE, admin.employmentStatus);
    }

    @Test
    void roleChangeUsesCurrentDbStateAndQueuesACompleteRoleNotification() {
        UserAccount admin = account(1L, "ADMIN-00001", AppRole.ADMIN);
        UserAccount employee = account(2L, "DEVELOPER-00002", AppRole.DEVELOPER);
        when(adminLock.lockSingleton()).thenReturn(Optional.of(new InitialAdminRegistration()));
        when(users.findByUserIdForUpdate(employee.userId)).thenReturn(Optional.of(employee));
        when(users.save(employee)).thenReturn(employee);
        when(emails.findTopByRecipientUserIdOrderByIdDesc(employee.id)).thenReturn(Optional.empty());
        when(outbox.findTopByUserIdOrderByIdDesc(employee.id)).thenReturn(Optional.empty());
        when(emails.save(any(EmailDeliveryLog.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.changeRole(admin, employee.userId, new ChangeRoleRequest(AppRole.TESTER, "Team change"));

        assertEquals(AppRole.TESTER, result.role());
        ArgumentCaptor<EmailDeliveryLog> queued = ArgumentCaptor.forClass(EmailDeliveryLog.class);
        verify(emails).save(queued.capture());
        assertEquals(EmailType.ROLE_CHANGE_NOTIFICATION, queued.getValue().emailType);
        assertEquals(EmailDeliveryStatus.PENDING, queued.getValue().deliveryStatus);
        assertEquals(Map.of(
                "previousRole", "DEVELOPER",
                "newRole", "TESTER",
                "effectiveAt", "2026-12-02T15:30+05:30"), queued.getValue().metadata);
    }

    @Test
    void ordinaryProvisioningAndRoleChangeCannotGrantAdministratorPrivileges() {
        UserAccount admin = account(1L, "ADMIN-00001", AppRole.ADMIN);
        UserAccount employee = account(2L, "DEVELOPER-00002", AppRole.DEVELOPER);
        when(adminLock.lockSingleton()).thenReturn(Optional.of(new InitialAdminRegistration()));
        when(users.findByUserIdForUpdate(employee.userId)).thenReturn(Optional.of(employee));

        ResponseStatusException provisionError = assertThrows(ResponseStatusException.class,
                () -> service.provision(admin,
                        new ProvisionEmployeeRequest("New User", "new@example.test", AppRole.ADMIN, true)));
        ResponseStatusException roleError = assertThrows(ResponseStatusException.class,
                () -> service.changeRole(admin, employee.userId,
                        new ChangeRoleRequest(AppRole.ADMIN, "Promote")));

        assertEquals(HttpStatus.CONFLICT, provisionError.getStatusCode());
        assertEquals(HttpStatus.CONFLICT, roleError.getStatusCode());
        org.mockito.Mockito.verify(keycloak,
                org.mockito.Mockito.never()).createUser(any(), any(), any());
    }

    @Test
    void roleChangePreservesImmutableEmployeeApplicationId() {
        UserAccount admin = account(1L, "ADMIN", AppRole.ADMIN);
        UserAccount employee = account(2L, "EMPLOYEE_0001", AppRole.DEVELOPER);
        when(adminLock.lockSingleton()).thenReturn(Optional.of(new InitialAdminRegistration()));
        when(users.findByUserIdForUpdate("EMPLOYEE_0001")).thenReturn(Optional.of(employee));
        when(users.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(emails.save(any(EmailDeliveryLog.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var updated = service.changeRole(admin, "EMPLOYEE_0001",
                new ChangeRoleRequest(AppRole.TESTER, "Team reassignment"));

        assertEquals("EMPLOYEE_0001", updated.userId());
        assertEquals(AppRole.TESTER, updated.role());
    }

    private static UserAccount account(Long id, String userId, AppRole role) {
        UserAccount account = new UserAccount();
        account.id = id;
        account.userId = userId;
        account.keycloakSubject = "subject-" + id;
        account.name = userId;
        account.email = userId.toLowerCase() + "@example.test";
        account.role = role;
        account.employmentStatus = EmploymentStatus.ACTIVE;
        return account;
    }
}
