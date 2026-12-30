package com.neuroforge.nexus.service;

import com.neuroforge.nexus.util.TrailingSlash;

import com.neuroforge.nexus.api.ApiModels.SessionDto;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.AuditLog;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class IdentityService {
    public static final String ADMIN_APPLICATION_ID = "ADMIN";
    private static final Logger logger = LoggerFactory.getLogger(IdentityService.class);
    private static final int PASSWORD_RESET_LIFESPAN_SECONDS = 900;

    private final UserRepository users;
    private final AuditLogRepository auditLogs;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final KeycloakAdminClient keycloak;
    private final String frontendUrl;
    private final String publicClientId;

    public IdentityService(
            UserRepository users,
            AuditLogRepository auditLogs,
            org.springframework.jdbc.core.JdbcTemplate jdbc,
            KeycloakAdminClient keycloak,
            @Value("${app.frontend-url:http://localhost:4200}") String frontendUrl,
            @Value("${keycloak.public-client-id:neuroforge-client}") String publicClientId) {
        this.users = users;
        this.auditLogs = auditLogs;
        this.jdbc = jdbc;
        this.keycloak = keycloak;
        this.frontendUrl = TrailingSlash.remove(frontendUrl);
        this.publicClientId = publicClientId;
    }

    @Transactional
    public SessionDto currentSession(Jwt token, AppRole requestedRole) {
        UserAccount user = users.findByKeycloakSubject(token.getSubject())
                .filter(account -> account.employmentStatus != EmploymentStatus.TERMINATED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No active employee account is associated with this Keycloak identity"));
        if (user.credentialStatus == CredentialStatus.DELIVERED) {
            user.credentialStatus = CredentialStatus.ACTIVE;
            user = users.save(user);
        }
        return session(user, requestedRole);
    }

    @Transactional
    public void requestPasswordReset(String rawEmail) {
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        Optional<UserAccount> maybeUser = users.findByEmailIgnoreCase(email);
        if (maybeUser.isEmpty()) {
            return;
        }
        UserAccount user = maybeUser.get();
        if (user.employmentStatus == EmploymentStatus.TERMINATED) {
            audit("PASSWORD_RESET_BLOCKED_TERMINATED", user, Map.of("employmentStatus", user.employmentStatus.name()));
            return;
        }
        try {
            if (!keycloak.isUserEnabled(user.keycloakSubject)) {
                audit("PASSWORD_RESET_BLOCKED_DISABLED", user, Map.of("reason", "Keycloak user disabled"));
                return;
            }
            keycloak.sendExecuteActionsEmail(
                    user.keycloakSubject,
                    List.of("UPDATE_PASSWORD"),
                    PASSWORD_RESET_LIFESPAN_SECONDS,
                    publicClientId,
                    frontendUrl + "/login");
            audit("PASSWORD_RESET_REQUESTED", user, Map.of("role", user.role.name()));
        } catch (RestClientException exception) {
            logger.warn("Password reset action email request failed for userId={}", user.userId, exception);
            audit("PASSWORD_RESET_FAILED", user, Map.of("error", "Keycloak reset email failed"));
        }
    }

    public String nextEmployeeApplicationId() {
        Long sequence = jdbc.queryForObject(
                "UPDATE user_id_sequences SET next_val = next_val + 1 WHERE role = ? RETURNING next_val - 1",
                Long.class,
                "EMPLOYEE");
        if (sequence == null) {
            throw new IllegalStateException("No employee application ID sequence configured");
        }
        return String.format(Locale.ROOT, "EMPLOYEE_%04d", sequence);
    }

    public void audit(String action, UserAccount actor, Map<String, Object> metadata) {
        AuditLog log = new AuditLog();
        log.actor = actor;
        log.action = action;
        log.targetType = "USER";
        log.targetId = actor == null ? null : actor.userId;
        log.correlationId = UUID.randomUUID().toString();
        log.metadata = metadata;
        auditLogs.save(log);
    }

    private SessionDto session(UserAccount user, AppRole requestedRole) {
        return new SessionDto(
                user.userId,
                user.keycloakSubject,
                user.name,
                user.email,
                List.of(user.role),
                user.role,
                requestedRole == null || user.role == requestedRole,
                user.employmentStatus);
    }
}
