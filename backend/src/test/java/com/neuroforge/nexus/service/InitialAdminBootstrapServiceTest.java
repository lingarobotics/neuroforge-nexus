package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.InitialAdminRegistration;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.InitialAdminRegistrationRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class InitialAdminBootstrapServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final InitialAdminRegistrationRepository adminLock = mock(InitialAdminRegistrationRepository.class);
    private final IdentityService identity = mock(IdentityService.class);
    private final KeycloakAdminClient keycloak = mock(KeycloakAdminClient.class);
    private final PlatformTransactionManager txManager = new PlatformTransactionManager() {
        @Override
        public SimpleTransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(org.springframework.transaction.TransactionStatus status) {}

        @Override
        public void rollback(org.springframework.transaction.TransactionStatus status) {}
    };

    @Test
    void adoptsExistingKeycloakIdentityWithoutOverwritingPassword() {
        InitialAdminRegistration lockRow = new InitialAdminRegistration();
        lockRow.id = 1L;
        lockRow.status = "INITIATED";
        when(adminLock.lockSingleton()).thenReturn(Optional.of(lockRow));
        when(users.findFirstByRoleOrderByIdAsc(AppRole.ADMIN)).thenReturn(Optional.empty());
        when(keycloak.provisionOrAdoptInitialAdmin(
                        "lingarobotics@gmail.com",
                        "Ramalingam J",
                        "89f28c99-d62f-4c49-a50c-58d67f7896a3"))
                .thenReturn(new KeycloakAdminClient.ProvisionedAdmin(
                        "89f28c99-d62f-4c49-a50c-58d67f7896a3",
                        "Ramalingam J",
                        true));
        when(users.findByKeycloakSubject("89f28c99-d62f-4c49-a50c-58d67f7896a3")).thenReturn(Optional.empty());
        when(users.findByEmailIgnoreCase("lingarobotics@gmail.com")).thenReturn(Optional.empty());
        when(users.saveAndFlush(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));

        InitialAdminBootstrapService service = new InitialAdminBootstrapService(
                users,
                adminLock,
                identity,
                keycloak,
                txManager,
                "lingarobotics@gmail.com",
                "Ramalingam J",
                "89f28c99-d62f-4c49-a50c-58d67f7896a3",
                "neuroforge-client",
                "http://localhost:4200");

        UserAccount result = service.bootstrapInitialAdmin();

        assertEquals("ADMIN", result.userId);
        assertEquals("89f28c99-d62f-4c49-a50c-58d67f7896a3", result.keycloakSubject);
        assertEquals(AppRole.ADMIN, result.role);
        assertEquals(EmploymentStatus.ACTIVE, result.employmentStatus);
        assertEquals(CredentialStatus.ACTIVE, result.credentialStatus);
        assertEquals("COMPLETED", lockRow.status);
        verify(keycloak, never()).ensureUsername(anyString(), anyString());
        verify(keycloak, never()).sendExecuteActionsEmail(anyString(), any(), anyInt(), anyString(), anyString());
        verify(identity).audit(eq("INITIAL_ADMIN_PROVISIONED"), eq(result), anyMap());
    }

    @Test
    void provisionsNewInitialAdminAndSynchronizesKeycloakUsername() {
        InitialAdminRegistration lockRow = new InitialAdminRegistration();
        lockRow.id = 1L;
        lockRow.status = "PENDING";
        when(adminLock.lockSingleton()).thenReturn(Optional.of(lockRow));
        when(users.findFirstByRoleOrderByIdAsc(AppRole.ADMIN)).thenReturn(Optional.empty());
        when(keycloak.provisionOrAdoptInitialAdmin(
                        "admin@example.test",
                        "Initial Administrator",
                        ""))
                .thenReturn(new KeycloakAdminClient.ProvisionedAdmin(
                        "new-admin-subject",
                        "Initial Administrator",
                        false));
        when(users.findByKeycloakSubject("new-admin-subject")).thenReturn(Optional.empty());
        when(users.findByEmailIgnoreCase("admin@example.test")).thenReturn(Optional.empty());
        when(users.saveAndFlush(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));

        InitialAdminBootstrapService service = new InitialAdminBootstrapService(
                users,
                adminLock,
                identity,
                keycloak,
                txManager,
                "admin@example.test",
                "Initial Administrator",
                "",
                "neuroforge-client",
                "http://localhost:4200");

        UserAccount result = service.bootstrapInitialAdmin();

        assertEquals("ADMIN", result.userId);
        assertEquals("new-admin-subject", result.keycloakSubject);
        assertEquals(AppRole.ADMIN, result.role);
        assertEquals(EmploymentStatus.ACTIVE, result.employmentStatus);
        assertEquals(CredentialStatus.ACTIVE, result.credentialStatus);
        assertEquals("COMPLETED", lockRow.status);
        verify(keycloak).ensureUsername("new-admin-subject", "ADMIN");
        verify(keycloak).sendExecuteActionsEmail(
                "new-admin-subject",
                java.util.List.of("UPDATE_PASSWORD"),
                24 * 60 * 60,
                "neuroforge-client",
                "http://localhost:4200/login");
        verify(identity).audit(eq("INITIAL_ADMIN_PROVISIONED"), eq(result), anyMap());
    }

    @Test
    void isIdempotentWhenAdminAlreadyExistsAndReconcilesActiveStatus() {
        InitialAdminRegistration lockRow = new InitialAdminRegistration();
        lockRow.id = 1L;
        lockRow.status = "PENDING";
        UserAccount existing = new UserAccount();
        existing.userId = "ADMIN-00001";
        existing.keycloakSubject = "89f28c99-d62f-4c49-a50c-58d67f7896a3";
        existing.email = "lingarobotics@gmail.com";
        existing.role = AppRole.ADMIN;
        existing.employmentStatus = EmploymentStatus.IN_NOTICE_PERIOD;
        existing.credentialStatus = CredentialStatus.DELIVERED;
        when(adminLock.lockSingleton()).thenReturn(Optional.of(lockRow));
        when(users.findFirstByRoleOrderByIdAsc(AppRole.ADMIN)).thenReturn(Optional.of(existing));
        when(users.saveAndFlush(existing)).thenReturn(existing);

        InitialAdminBootstrapService service = new InitialAdminBootstrapService(
                users,
                adminLock,
                identity,
                keycloak,
                txManager,
                "lingarobotics@gmail.com",
                "Ramalingam J",
                "89f28c99-d62f-4c49-a50c-58d67f7896a3",
                "neuroforge-client",
                "http://localhost:4200");

        UserAccount result = service.bootstrapInitialAdmin();

        assertEquals("ADMIN", result.userId);
        assertEquals(EmploymentStatus.ACTIVE, result.employmentStatus);
        assertEquals(CredentialStatus.ACTIVE, result.credentialStatus);
        assertEquals("COMPLETED", lockRow.status);
        verify(keycloak, never()).provisionOrAdoptInitialAdmin(anyString(), anyString(), anyString());
        verify(keycloak, never()).sendExecuteActionsEmail(anyString(), any(), anyInt(), anyString(), anyString());
    }

    @Test
    void preservesTransferredAdminWhenDifferentAdminAlreadyExists() {
        InitialAdminRegistration lockRow = new InitialAdminRegistration();
        lockRow.id = 1L;
        lockRow.status = "COMPLETED";
        UserAccount transferredAdmin = new UserAccount();
        transferredAdmin.userId = "ADMIN-00002";
        transferredAdmin.keycloakSubject = "transferred-subject";
        transferredAdmin.email = "successor@example.test";
        transferredAdmin.role = AppRole.ADMIN;
        transferredAdmin.employmentStatus = EmploymentStatus.ACTIVE;
        transferredAdmin.credentialStatus = CredentialStatus.ACTIVE;
        when(adminLock.lockSingleton()).thenReturn(Optional.of(lockRow));
        when(users.findFirstByRoleOrderByIdAsc(AppRole.ADMIN)).thenReturn(Optional.of(transferredAdmin));

        InitialAdminBootstrapService service = new InitialAdminBootstrapService(
                users,
                adminLock,
                identity,
                keycloak,
                txManager,
                "lingarobotics@gmail.com",
                "Ramalingam J",
                "89f28c99-d62f-4c49-a50c-58d67f7896a3",
                "neuroforge-client",
                "http://localhost:4200");

        UserAccount result = service.bootstrapInitialAdmin();

        assertEquals("ADMIN-00002", result.userId);
        verify(keycloak, never()).provisionOrAdoptInitialAdmin(anyString(), anyString(), anyString());
        verify(users, never()).saveAndFlush(any(UserAccount.class));
    }

    @Test
    void rejectsBootstrapWhenInitialAdminEmailIsMissing() {
        InitialAdminBootstrapService service = new InitialAdminBootstrapService(
                users, adminLock, identity, keycloak, txManager, "", "Admin", "",
                "neuroforge-client", "http://localhost:4200");

        assertThrows(IllegalStateException.class, service::bootstrapInitialAdmin);
        verify(adminLock, never()).lockSingleton();
    }

    @Test
    void rejectsBootstrapWhenNonAdminAccountAlreadyUsesConfiguredIdentity() {
        InitialAdminRegistration lockRow = new InitialAdminRegistration();
        lockRow.id = 1L;
        lockRow.status = "PENDING";
        when(adminLock.lockSingleton()).thenReturn(Optional.of(lockRow));
        when(users.findFirstByRoleOrderByIdAsc(AppRole.ADMIN)).thenReturn(Optional.empty());
        when(keycloak.provisionOrAdoptInitialAdmin("admin@example.test", "Admin", ""))
                .thenReturn(new KeycloakAdminClient.ProvisionedAdmin("existing-subject", "Admin", false));
        when(users.findByKeycloakSubject("existing-subject")).thenReturn(Optional.of(new UserAccount()));

        InitialAdminBootstrapService service = new InitialAdminBootstrapService(
                users, adminLock, identity, keycloak, txManager, "admin@example.test", "Admin", "",
                "neuroforge-client", "http://localhost:4200");

        assertThrows(IllegalStateException.class, service::bootstrapInitialAdmin);
        verify(users, never()).saveAndFlush(any(UserAccount.class));
    }
}
