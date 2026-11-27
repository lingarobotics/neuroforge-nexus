package com.neuroforge.nexus.service;

import com.neuroforge.nexus.api.ApiModels.ProvisionEmployeeRequest;
import com.neuroforge.nexus.api.ApiModels.UserDto;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.AuditLog;
import com.neuroforge.nexus.domain.DeactivationOutbox;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.DeactivationOutboxRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EmployeeService {
    private final UserRepository users;
    private final DeactivationOutboxRepository outbox;
    private final AuditLogRepository auditLogs;
    private final IdentityService identity;
    private final KeycloakAdminClient keycloak;
    private final int maxAttempts;

    public EmployeeService(
            UserRepository users,
            DeactivationOutboxRepository outbox,
            AuditLogRepository auditLogs,
            IdentityService identity,
            KeycloakAdminClient keycloak,
            @Value("${deactivation.max-attempts:5}") int maxAttempts) {
        this.users = users;
        this.outbox = outbox;
        this.auditLogs = auditLogs;
        this.identity = identity;
        this.keycloak = keycloak;
        this.maxAttempts = maxAttempts;
    }

    @Transactional(readOnly = true)
    public List<UserDto> listEmployees() {
        return users.findAllByOrderByIdAsc().stream().map(EmployeeService::toDto).toList();
    }

    @Transactional
    public UserDto provision(UserAccount actor, ProvisionEmployeeRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An employee with this email already exists");
        }
        String subject = keycloak.createUser(request.name().trim(), email);
        try {
            UserAccount user = new UserAccount();
            user.keycloakSubject = subject;
            user.name = request.name().trim();
            user.email = email;
            user.role = request.role();
            user.employmentStatus = EmploymentStatus.ACTIVE;
            user.userId = identity.formatUserId(request.role(), identity.nextUserId(request.role()));
            user = users.saveAndFlush(user);
            audit("EMPLOYEE_PROVISIONED", actor, user.userId);
            return toDto(user);
        } catch (RuntimeException exception) {
            try {
                keycloak.deleteUser(subject);
            } catch (RuntimeException cleanupFailure) {
                exception.addSuppressed(cleanupFailure);
            }
            throw exception;
        }
    }

    @Transactional
    public UserDto changeEmploymentStatus(UserAccount actor, String userId, EmploymentStatus requestedStatus) {
        UserAccount employee = users.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
        if (!employee.employmentStatus.canTransitionTo(requestedStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Employment status must transition ACTIVE -> IN_NOTICE_PERIOD -> NOT_EMPLOYED");
        }

        employee.employmentStatus = requestedStatus;
        employee = users.save(employee);
        if (requestedStatus == EmploymentStatus.NOT_EMPLOYED) {
            DeactivationOutbox event = new DeactivationOutbox();
            event.userId = employee.id;
            event.keycloakSubject = employee.keycloakSubject;
            event.maxAttempts = maxAttempts;
            event.status = "PENDING";
            outbox.save(event);
        }
        audit("EMPLOYMENT_STATUS_CHANGED_TO_" + requestedStatus.name(), actor, employee.userId);
        return toDto(employee);
    }

    @Transactional
    public void retryDeactivation(UserAccount actor, String userId) {
        UserAccount employee = users.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
        if (employee.employmentStatus != EmploymentStatus.NOT_EMPLOYED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only former employees can be deactivated");
        }
        List<DeactivationOutbox> failed = outbox.findAllByUserIdAndStatus(employee.id, "FAILED");
        if (failed.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No failed Keycloak deactivation is available");
        }
        for (DeactivationOutbox event : failed) {
            event.status = "PENDING";
            event.attempts = 0;
            event.lastError = null;
            event.nextAttemptAt = LocalDateTime.now();
            outbox.save(event);
        }
        audit("KEYCLOAK_DEACTIVATION_RETRIED", actor, employee.userId);
    }

    static UserDto toDto(UserAccount user) {
        return new UserDto(user.userId, user.keycloakSubject, user.name, user.email,
                user.role, user.employmentStatus, user.createdAt, user.updatedAt);
    }

    private void audit(String action, UserAccount actor, String targetId) {
        AuditLog log = new AuditLog();
        log.actor = actor;
        log.action = action;
        log.targetType = "USER";
        log.targetId = targetId;
        auditLogs.save(log);
    }
}
