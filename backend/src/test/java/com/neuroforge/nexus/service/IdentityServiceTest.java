package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;

class IdentityServiceTest {
    private final UserRepository users = org.mockito.Mockito.mock(UserRepository.class);
    private final AuditLogRepository auditLogs = org.mockito.Mockito.mock(AuditLogRepository.class);
    private final JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final KeycloakAdminClient keycloak = org.mockito.Mockito.mock(KeycloakAdminClient.class);
    private final IdentityService identity = new IdentityService(
            users, auditLogs, jdbc, keycloak, "http://localhost:4200", "neuroforge-client");

    @Test
    void currentSessionAllowsUnverifiedEmailAndActivatesDeliveredCredentials() {
        UserAccount account = new UserAccount();
        account.userId = "DEVELOPER-00001";
        account.keycloakSubject = "subject-1";
        account.name = "Asha Rao";
        account.email = "developer@example.test";
        account.role = AppRole.DEVELOPER;
        account.employmentStatus = EmploymentStatus.ACTIVE;
        account.credentialStatus = CredentialStatus.DELIVERED;
        when(users.findByKeycloakSubject("subject-1")).thenReturn(Optional.of(account));
        when(users.save(account)).thenReturn(account);
        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("subject-1")
                .claim("email", "developer@example.test")
                .claim("email_verified", false)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();

        var session = identity.currentSession(token, AppRole.TESTER);

        assertEquals(AppRole.DEVELOPER, session.activeRole());
        assertEquals(false, session.selectedRoleMatch());
        assertEquals(CredentialStatus.ACTIVE, account.credentialStatus);
    }

    @Test
    void generatesSequentialEmployeeApplicationIdsIndependentlyOfRoles() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq("EMPLOYEE")))
                .thenReturn(1L, 2L, 12L);

        assertEquals("EMPLOYEE_0001", identity.nextEmployeeApplicationId());
        assertEquals("EMPLOYEE_0002", identity.nextEmployeeApplicationId());
        assertEquals("EMPLOYEE_0012", identity.nextEmployeeApplicationId());
    }
}
