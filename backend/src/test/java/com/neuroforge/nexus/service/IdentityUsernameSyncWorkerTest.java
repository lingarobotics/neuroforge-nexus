package com.neuroforge.nexus.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.UserRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

class IdentityUsernameSyncWorkerTest {
    @Test
    void synchronizesExistingEmployeeIdsForEmailBasedLegacyAccounts() {
        UserRepository users = mock(UserRepository.class);
        KeycloakAdminClient keycloak = mock(KeycloakAdminClient.class);
        UserAccount employee = new UserAccount();
        employee.userId = "PROJECTMANAGER-00008";
        employee.keycloakSubject = "legacy-subject";
        when(users.findAllByEmploymentStatusNotOrderByIdAsc(EmploymentStatus.TERMINATED))
                .thenReturn(List.of(employee));

        new IdentityUsernameSyncWorker(users, keycloak, "").synchronizeEmployeeLoginNames();

        verify(keycloak).ensureUsername("legacy-subject", "PROJECTMANAGER-00008");
    }

    @Test
    void skipsConfiguredInitialAdminSubjectEvenAfterRoleChangeWhileSyncingOthers() {
        UserRepository users = mock(UserRepository.class);
        KeycloakAdminClient keycloak = mock(KeycloakAdminClient.class);

        UserAccount formerInitialAdmin = new UserAccount();
        formerInitialAdmin.userId = "ADMIN-00001";
        formerInitialAdmin.keycloakSubject = "89f28c99-d62f-4c49-a50c-58d67f7896a3";
        formerInitialAdmin.role = AppRole.DEVELOPER;

        UserAccount transferredAdmin = new UserAccount();
        transferredAdmin.userId = "ADMIN-00002";
        transferredAdmin.keycloakSubject = "new-admin-subject";
        transferredAdmin.role = AppRole.ADMIN;

        UserAccount employee = new UserAccount();
        employee.userId = "DEVELOPER-00003";
        employee.keycloakSubject = "developer-subject";
        employee.role = AppRole.DEVELOPER;

        when(users.findAllByEmploymentStatusNotOrderByIdAsc(EmploymentStatus.TERMINATED))
                .thenReturn(List.of(formerInitialAdmin, transferredAdmin, employee));

        new IdentityUsernameSyncWorker(users, keycloak, " 89f28c99-d62f-4c49-a50c-58d67f7896a3 ")
                .synchronizeEmployeeLoginNames();

        verify(keycloak, never()).ensureUsername("89f28c99-d62f-4c49-a50c-58d67f7896a3", "ADMIN-00001");
        verify(keycloak).ensureUsername("new-admin-subject", "ADMIN-00002");
        verify(keycloak).ensureUsername("developer-subject", "DEVELOPER-00003");
    }

    @Test
    void handlesUnsetConfiguredSubjectSafely() {
        UserRepository users = mock(UserRepository.class);
        KeycloakAdminClient keycloak = mock(KeycloakAdminClient.class);
        UserAccount employee = new UserAccount();
        employee.userId = "TESTER-00001";
        employee.keycloakSubject = "tester-subject";
        when(users.findAllByEmploymentStatusNotOrderByIdAsc(EmploymentStatus.TERMINATED))
                .thenReturn(List.of(employee));

        new IdentityUsernameSyncWorker(users, keycloak, null).synchronizeEmployeeLoginNames();

        verify(keycloak).ensureUsername("tester-subject", "TESTER-00001");
    }
}
