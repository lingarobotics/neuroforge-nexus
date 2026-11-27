package com.neuroforge.nexus.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class AccessServiceTest {
    @Test
    void databaseRoleOverridesRolesClaimedByKeycloak() {
        UserRepository users = org.mockito.Mockito.mock(UserRepository.class);
        UserAccount account = new UserAccount();
        account.keycloakSubject = "subject-1";
        account.role = AppRole.DEVELOPER;
        account.employmentStatus = EmploymentStatus.ACTIVE;
        when(users.findByKeycloakSubject("subject-1")).thenReturn(Optional.of(account));

        Jwt token = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject("subject-1")
                .claim("email", "developer@example.com")
                .claim("client_roles", List.of("ADMIN"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();
        AccessService access = new AccessService(users);

        assertFalse(access.hasRole(new JwtAuthenticationToken(token), AppRole.ADMIN));
        assertTrue(access.hasRole(new JwtAuthenticationToken(token), AppRole.DEVELOPER));
    }

    @Test
    void inactiveEmploymentNeverGrantsApplicationAccess() {
        UserRepository users = org.mockito.Mockito.mock(UserRepository.class);
        UserAccount account = new UserAccount();
        account.keycloakSubject = "subject-2";
        account.role = AppRole.ADMIN;
        account.employmentStatus = EmploymentStatus.NOT_EMPLOYED;
        when(users.findByKeycloakSubject("subject-2")).thenReturn(Optional.of(account));

        Jwt token = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject("subject-2")
                .claim("email", "former-admin@example.com")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();

        assertFalse(new AccessService(users).hasRole(new JwtAuthenticationToken(token), AppRole.ADMIN));
    }
}
