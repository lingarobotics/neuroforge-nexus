package com.neuroforge.nexus.service;

import com.neuroforge.nexus.api.ApiModels.SessionDto;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.AuditLog;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.InitialAdminRegistration;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.InitialAdminRegistrationRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class IdentityService {
    private final UserRepository users;
    private final InitialAdminRegistrationRepository registrationRepository;
    private final AuditLogRepository auditLogs;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final String authorizedAdminEmail;

    public IdentityService(
            UserRepository users,
            InitialAdminRegistrationRepository registrationRepository,
            AuditLogRepository auditLogs,
            org.springframework.jdbc.core.JdbcTemplate jdbc,
            @Value("${initial.admin.email:}") String authorizedAdminEmail) {
        this.users = users;
        this.registrationRepository = registrationRepository;
        this.auditLogs = auditLogs;
        this.jdbc = jdbc;
        this.authorizedAdminEmail = authorizedAdminEmail.trim().toLowerCase(Locale.ROOT);
    }

    @Transactional
    public SessionDto registerInitialAdmin(Jwt token) {
        String email = token.getClaimAsString("email");
        if (authorizedAdminEmail.isBlank() || email == null
                || !authorizedAdminEmail.equals(email.trim().toLowerCase(Locale.ROOT))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "The authenticated Keycloak account is not the configured initial administrator");
        }

        InitialAdminRegistration registration = registrationRepository.lockSingleton()
                .orElseThrow(() -> new IllegalStateException("Initial administrator registration row is missing"));
        if (!"PENDING".equals(registration.status) || users.existsByRole(AppRole.ADMIN)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Initial administrator registration has already been completed");
        }

        UserAccount user = new UserAccount();
        user.keycloakSubject = token.getSubject();
        user.email = email.trim().toLowerCase(Locale.ROOT);
        user.name = token.getClaimAsString("name");
        if (user.name == null || user.name.isBlank()) {
            user.name = token.getClaimAsString("preferred_username");
        }
        if (user.name == null || user.name.isBlank()) {
            user.name = user.email;
        }
        user.role = AppRole.ADMIN;
        user.employmentStatus = EmploymentStatus.ACTIVE;
        user.userId = formatUserId(AppRole.ADMIN, nextUserId(AppRole.ADMIN));
        user = users.save(user);

        registration.authorizedEmail = authorizedAdminEmail;
        registration.status = "COMPLETED";
        registration.completedAt = LocalDateTime.now();
        registrationRepository.save(registration);
        audit("INITIAL_ADMIN_REGISTERED", user);
        return session(user, AppRole.ADMIN);
    }

    @Transactional(readOnly = true)
    public SessionDto currentSession(Jwt token, AppRole requestedRole) {
        UserAccount user = users.findByKeycloakSubject(token.getSubject())
                .filter(account -> account.employmentStatus == EmploymentStatus.ACTIVE)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No active employee account is associated with this Keycloak identity"));
        return session(user, requestedRole);
    }

    public long nextUserId(AppRole role) {
        Long sequence = jdbc.queryForObject(
                "UPDATE user_id_sequences SET next_val = next_val + 1 WHERE role = ? RETURNING next_val - 1",
                Long.class,
                role.name());
        if (sequence == null) {
            throw new IllegalStateException("No user ID sequence configured for role " + role);
        }
        return sequence;
    }

    public String formatUserId(AppRole role, long sequence) {
        return role.name().replace("_", "") + "-" + String.format(Locale.ROOT, "%05d", sequence);
    }

    public void audit(String action, UserAccount actor) {
        AuditLog log = new AuditLog();
        log.actor = actor;
        log.action = action;
        log.targetType = "USER";
        log.targetId = actor == null ? null : actor.userId;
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
