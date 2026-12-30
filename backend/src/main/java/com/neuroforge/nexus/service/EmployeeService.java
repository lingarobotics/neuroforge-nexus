package com.neuroforge.nexus.service;

import com.neuroforge.nexus.util.TrailingSlash;

import com.neuroforge.nexus.api.ApiModels.ChangeRoleRequest;
import com.neuroforge.nexus.api.ApiModels.CredentialDeliveryResponse;
import com.neuroforge.nexus.api.ApiModels.EmailDeliveryDto;
import com.neuroforge.nexus.api.ApiModels.EmployeeSummaryDto;
import com.neuroforge.nexus.api.ApiModels.NoticePeriodRequest;
import com.neuroforge.nexus.api.ApiModels.ProvisionEmployeeRequest;
import com.neuroforge.nexus.api.ApiModels.TerminateEmployeeRequest;
import com.neuroforge.nexus.api.ApiModels.UserDto;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.AuditLog;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.DeactivationOutbox;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.ProjectMembership;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.email.EmailDeliveryLog;
import com.neuroforge.nexus.email.EmailDeliveryLogRepository;
import com.neuroforge.nexus.email.EmailDeliveryStatus;
import com.neuroforge.nexus.email.EmailType;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.InitialAdminRegistrationRepository;
import com.neuroforge.nexus.repository.DeactivationOutboxRepository;
import com.neuroforge.nexus.repository.ProjectMembershipRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EmployeeService {
    private static final Logger logger = LoggerFactory.getLogger(EmployeeService.class);
    private static final int PASSWORD_SETUP_LIFESPAN_SECONDS = 24 * 60 * 60;

    private final UserRepository users;
    private final DeactivationOutboxRepository outbox;
    private final ProjectMembershipRepository memberships;
    private final EmailDeliveryLogRepository emailDeliveryLogs;
    private final AuditLogRepository auditLogs;
    private final InitialAdminRegistrationRepository adminLock;
    private final IdentityService identity;
    private final KeycloakAdminClient keycloak;
    private final TransactionTemplate txTemplate;
    private final int maxAttempts;
    private final long retryCooldownMinutes;
    private final NoticePeriodPolicy noticePeriodPolicy;
    private final String publicClientId;
    private final String frontendUrl;

    public EmployeeService(
            UserRepository users,
            DeactivationOutboxRepository outbox,
            ProjectMembershipRepository memberships,
            EmailDeliveryLogRepository emailDeliveryLogs,
            AuditLogRepository auditLogs,
            InitialAdminRegistrationRepository adminLock,
            IdentityService identity,
            KeycloakAdminClient keycloak,
            PlatformTransactionManager transactionManager,
            @Value("${deactivation.max-attempts:5}") int maxAttempts,
            @Value("${deactivation.retry-cooldown-minutes:60}") long retryCooldownMinutes,
            NoticePeriodPolicy noticePeriodPolicy,
            @Value("${keycloak.public-client-id:neuroforge-client}") String publicClientId,
            @Value("${app.frontend-url:http://localhost:4200}") String frontendUrl) {
        this.users = users;
        this.outbox = outbox;
        this.memberships = memberships;
        this.emailDeliveryLogs = emailDeliveryLogs;
        this.auditLogs = auditLogs;
        this.adminLock = adminLock;
        this.identity = identity;
        this.keycloak = keycloak;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.maxAttempts = maxAttempts;
        this.retryCooldownMinutes = retryCooldownMinutes;
        this.noticePeriodPolicy = noticePeriodPolicy;
        this.publicClientId = publicClientId;
        this.frontendUrl = TrailingSlash.remove(frontendUrl);
    }

    @Transactional(readOnly = true)
    public List<UserDto> listEmployees() {
        return users.findAllByOrderByIdAsc().stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<EmployeeSummaryDto> listDirectory() {
        return users.findAllByEmploymentStatusNotOrderByIdAsc(EmploymentStatus.TERMINATED).stream()
                .map(user -> new EmployeeSummaryDto(
                        user.userId, user.name, user.email, user.role, user.employmentStatus))
                .toList();
    }

    @Transactional
    public UserDto provision(UserAccount actor, ProvisionEmployeeRequest request) {
        if (!request.emailOwnershipVerified()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Employee email ownership must be verified before provisioning");
        }
        if (request.role() == AppRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Use Transfer Admin Access to grant administrator privileges");
        }
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An employee with this email already exists");
        }
        String userId = identity.nextEmployeeApplicationId();
        String subject = keycloak.createUser(request.name().trim(), email, userId);
        try {
            UserAccount user = new UserAccount();
            user.keycloakSubject = subject;
            user.name = request.name().trim();
            user.email = email;
            user.role = request.role();
            user.employmentStatus = EmploymentStatus.ACTIVE;
            user.credentialStatus = CredentialStatus.PENDING_APPROVAL;
            user.userId = userId;
            user = users.saveAndFlush(user);
            audit("EMPLOYEE_PROVISIONED", actor, user.userId,
                    Map.of(
                            "role", user.role.name(),
                            "credentialStatus", user.credentialStatus.name(),
                            "emailOwnershipVerified", request.emailOwnershipVerified()));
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

    public CredentialDeliveryResponse sendCredentials(UserAccount actor, String userId) {
        UserAccount employee = findEmployee(userId);
        if (employee.employmentStatus == EmploymentStatus.TERMINATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot send a password setup link to a terminated employee");
        }
        if (employee.credentialStatus == CredentialStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Employee account is already active; use password recovery instead");
        }
        if (employee.credentialStatus == CredentialStatus.DELIVERED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A password setup email has already been accepted; request another setup link if needed");
        }
        return deliverPasswordSetup(actor, employee, EmailType.CREDENTIAL_DELIVERY, false, null);
    }

    public CredentialDeliveryResponse reissueCredentials(UserAccount actor, String userId) {
        UserAccount employee = findEmployee(userId);
        if (employee.employmentStatus == EmploymentStatus.TERMINATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot resend a password setup link to a terminated employee");
        }
        if (employee.credentialStatus == CredentialStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot resend a password setup link for an active employee; use password recovery instead");
        }
        return deliverPasswordSetup(actor, employee, EmailType.CREDENTIAL_REISSUE, true, null);
    }

    public CredentialDeliveryResponse retryCredentialDelivery(UserAccount actor, String userId) {
        UserAccount employee = findEmployee(userId);
        if (employee.employmentStatus == EmploymentStatus.TERMINATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot retry credential delivery for a terminated employee");
        }
        if (employee.credentialStatus != CredentialStatus.FAILED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "No failed password setup email is pending retry for this employee");
        }
        EmailDeliveryLog failedLog = emailDeliveryLogs
                .findTopByRecipientUserIdAndEmailTypeInAndDeliveryStatusOrderByIdDesc(
                        employee.id,
                        List.of(EmailType.CREDENTIAL_DELIVERY, EmailType.CREDENTIAL_REISSUE),
                        EmailDeliveryStatus.FAILED)
                .orElse(null);
        EmailType type = failedLog != null ? failedLog.emailType : EmailType.CREDENTIAL_DELIVERY;
        return deliverPasswordSetup(
                actor, employee, type, type == EmailType.CREDENTIAL_REISSUE, failedLog);
    }

    private CredentialDeliveryResponse deliverPasswordSetup(
            UserAccount actor,
            UserAccount employee,
            EmailType emailType,
            boolean isReissue,
            EmailDeliveryLog existingFailedLog) {
        EmailDeliveryLog pendingLog = txTemplate.execute(status -> {
            EmailDeliveryLog log = existingFailedLog == null
                    ? new EmailDeliveryLog()
                    : emailDeliveryLogs.findById(existingFailedLog.id).orElse(existingFailedLog);
            log.recipientUserId = employee.id;
            log.recipientEmail = employee.email;
            log.emailType = emailType;
            log.deliveryStatus = EmailDeliveryStatus.PENDING;
            log.attempts++;
            log.lastAttemptAt = LocalDateTime.now();
            log.sentAt = null;
            log.providerMessageId = null;
            log.failureReason = null;
            log.lockedAt = null;
            log.initiatedBy = actor == null ? null : actor.id;
            if (log.eventKey == null) {
                log.eventKey = "credential-setup:" + employee.id + ":" + UUID.randomUUID();
            }
            return emailDeliveryLogs.save(log);
        });
        if (pendingLog == null) {
            throw new IllegalStateException("Credential setup email could not be recorded");
        }

        EmailDeliveryStatus status;
        try {
            keycloak.sendExecuteActionsEmail(
                    employee.keycloakSubject,
                    List.of("UPDATE_PASSWORD"),
                    PASSWORD_SETUP_LIFESPAN_SECONDS,
                    publicClientId,
                    frontendUrl + "/login");
            status = EmailDeliveryStatus.ACCEPTED;
        } catch (RestClientException exception) {
            logger.warn("Keycloak password setup email request failed for userId={}", employee.userId, exception);
            status = EmailDeliveryStatus.FAILED;
        }

        EmailDeliveryStatus deliveryStatus = status;
        CredentialDeliveryResponse response = txTemplate.execute(transaction -> {
            EmailDeliveryLog log = emailDeliveryLogs.findById(pendingLog.id).orElse(pendingLog);
            log.deliveryStatus = deliveryStatus;
            log.sentAt = deliveryStatus == EmailDeliveryStatus.ACCEPTED ? LocalDateTime.now() : null;
            log.failureReason = deliveryStatus == EmailDeliveryStatus.FAILED
                    ? "Keycloak password setup email request failed"
                    : null;
            log = emailDeliveryLogs.save(log);

            UserAccount current = findEmployee(employee.userId);
            current.credentialStatus = deliveryStatus == EmailDeliveryStatus.ACCEPTED
                    ? CredentialStatus.DELIVERED
                    : CredentialStatus.FAILED;
            current = users.save(current);
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("emailType", emailType.name());
            metadata.put("deliveryStatus", log.deliveryStatus.name());
            metadata.put("emailDeliveryLogId", log.id);
            audit(deliveryStatus == EmailDeliveryStatus.ACCEPTED
                            ? (isReissue ? "CREDENTIALS_REISSUED" : "CREDENTIALS_SENT")
                            : "CREDENTIAL_DELIVERY_FAILED",
                    actor, current.userId, metadata);
            return new CredentialDeliveryResponse(toDto(current), toEmailDto(log));
        });
        if (response == null) {
            throw new IllegalStateException("Credential setup delivery result could not be recorded");
        }
        return response;
    }

    @Transactional
    public UserDto initiateNoticePeriod(UserAccount actor, String userId, NoticePeriodRequest request) {
        UserAccount employee = users.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
        if (employee.role == AppRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Administrators must remain ACTIVE and cannot enter a notice period");
        }
        if (!employee.employmentStatus.canTransitionTo(EmploymentStatus.IN_NOTICE_PERIOD)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only ACTIVE employees can move into notice period");
        }
        EmploymentStatus previousStatus = employee.employmentStatus;
        LocalDate noticeStartDate = noticePeriodPolicy.startDate();
        LocalDateTime now = noticePeriodPolicy.localDateTimeNow();
        employee.employmentStatus = EmploymentStatus.IN_NOTICE_PERIOD;
        employee.noticePeriodStartedAt = now;
        employee.noticeStartDate = noticeStartDate;
        employee.expectedLastWorkingDate = noticePeriodPolicy.expectedLastWorkingDate(noticeStartDate);
        employee.noticePeriodReason = request.reason().trim();
        employee = users.save(employee);
        enqueueLifecycleEmail(employee, EmailType.EMPLOYMENT_NOTICE_NOTIFICATION, actor);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("previousStatus", previousStatus.name());
        metadata.put("newStatus", EmploymentStatus.IN_NOTICE_PERIOD.name());
        metadata.put("noticePeriodStartDate", noticeStartDate.toString());
        metadata.put("expectedLastWorkingDate", employee.expectedLastWorkingDate.toString());
        metadata.put("noticePeriodDays", noticePeriodPolicy.noticePeriodDays());
        metadata.put("reason", employee.noticePeriodReason);
        metadata.put("actorUserId", actor.userId);
        audit("EMPLOYMENT_NOTICE_PERIOD_INITIATED", actor, employee.userId, metadata);
        return toDto(employee);
    }

    public UserDto terminateEmployee(UserAccount actor, String userId, TerminateEmployeeRequest request) {
        TerminationOutcome outcome = txTemplate.execute(status -> {
            UserAccount employee = users.findByUserIdForUpdate(userId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
            if (actor != null && actor.id.equals(employee.id)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Administrators cannot terminate their own account");
            }
            if (employee.role == AppRole.ADMIN) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Administrator access must be transferred before employment can be terminated");
            }
            if (actor == null && (employee.employmentStatus != EmploymentStatus.IN_NOTICE_PERIOD
                    || employee.expectedLastWorkingDate == null
                    || employee.expectedLastWorkingDate.isAfter(noticePeriodPolicy.today()))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Employee is not eligible for notice-period termination");
            }
            if (!employee.employmentStatus.canTransitionTo(EmploymentStatus.TERMINATED)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Employee is already terminated");
            }

            EmploymentStatus previousStatus = employee.employmentStatus;
            LocalDateTime now = noticePeriodPolicy.localDateTimeNow();
            LocalDate effectiveDate = request.effectiveDate() != null
                    ? request.effectiveDate()
                    : noticePeriodPolicy.today();
            String reason = request.reason().trim();

            employee.employmentStatus = EmploymentStatus.TERMINATED;
            employee.terminatedAt = now;
            employee.terminationEffectiveDate = effectiveDate;
            employee.terminationReason = reason;
            employee = users.save(employee);
            enqueueLifecycleEmail(employee, EmailType.EMPLOYMENT_TERMINATION_NOTIFICATION, actor);

            List<ProjectMembership> activeMemberships = memberships.findAllByUserIdAndEndedAtIsNull(employee.id);
            for (ProjectMembership membership : activeMemberships) {
                membership.assignmentStatus = "ENDED";
                membership.endedAt = now;
            }
            memberships.saveAll(activeMemberships);

            DeactivationOutbox event = new DeactivationOutbox();
            event.userId = employee.id;
            event.keycloakSubject = employee.keycloakSubject;
            event.eventKey = "employee-termination:" + employee.id;
            event.maxAttempts = maxAttempts;
            event.status = "PROCESSING";
            event.lockedAt = now;
            event.lockedBy = "termination-" + UUID.randomUUID();
            event.nextAttemptAt = now;
            event = outbox.save(event);

            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("previousStatus", previousStatus.name());
            metadata.put("newStatus", EmploymentStatus.TERMINATED.name());
            metadata.put("effectiveDate", effectiveDate.toString());
            metadata.put("reason", reason);
            metadata.put("endedProjectMemberships", activeMemberships.size());
            metadata.put("actorUserId", actor == null ? "NOTICE_PERIOD_SCHEDULER" : actor.userId);
            audit("EMPLOYEE_TERMINATED", actor, employee.userId, metadata);

            return new TerminationOutcome(employee, event);
        });

        try {
            keycloak.deactivateUser(outcome.employee.keycloakSubject);
            txTemplate.executeWithoutResult(status -> {
                DeactivationOutbox savedEvent = outbox.findById(outcome.outboxEvent.id).orElse(outcome.outboxEvent);
                savedEvent.attempts = savedEvent.attempts + 1;
                savedEvent.lastAttemptAt = LocalDateTime.now();
                savedEvent.status = "COMPLETED";
                savedEvent.lastError = null;
                outbox.save(savedEvent);
            });
        } catch (RestClientException | IllegalStateException exception) {
            logger.warn("Immediate Keycloak deactivation failed for userId={}; queued for retry",
                    outcome.employee.userId, exception);
            txTemplate.executeWithoutResult(status -> {
                DeactivationOutbox savedEvent = outbox.findById(outcome.outboxEvent.id).orElse(outcome.outboxEvent);
                savedEvent.attempts = savedEvent.attempts + 1;
                savedEvent.lastAttemptAt = LocalDateTime.now();
                savedEvent.lastError = exception.getMessage();
                savedEvent.lockedAt = null;
                savedEvent.lockedBy = null;
                if (savedEvent.attempts >= savedEvent.maxAttempts) {
                    savedEvent.status = "FAILED";
                } else {
                    savedEvent.nextAttemptAt = LocalDateTime.now().plusMinutes(retryCooldownMinutes);
                }
                outbox.save(savedEvent);
            });
        }

        return toDto(findEmployee(userId));
    }

    public void terminateDueNoticePeriod(String userId, LocalDate evaluatedDate) {
        UserAccount employee = users.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
        if (employee.expectedLastWorkingDate == null || employee.expectedLastWorkingDate.isAfter(evaluatedDate)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Employee is not eligible for notice-period termination");
        }
        terminateEmployee(null, userId,
                new TerminateEmployeeRequest("Notice period completed", employee.expectedLastWorkingDate));
    }

    public UserDto changeEmploymentStatus(
            UserAccount actor, String userId, EmploymentStatus requestedStatus, String reason, LocalDate effectiveDate) {
        if (requestedStatus == EmploymentStatus.IN_NOTICE_PERIOD) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An employee resignation request must be approved before entering notice period");
        }
        if (requestedStatus == EmploymentStatus.TERMINATED) {
            String resolvedReason = (reason == null || reason.isBlank()) ? "Employment terminated" : reason;
            return terminateEmployee(actor, userId, new TerminateEmployeeRequest(resolvedReason, effectiveDate));
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Cannot transition employment status back to ACTIVE through standard lifecycle controls");
    }

    @Transactional
    public UserDto changeRole(UserAccount actor, String userId, ChangeRoleRequest request) {
        adminLock.lockSingleton()
                .orElseThrow(() -> new IllegalStateException("Administrator coordination row is missing"));
        UserAccount employee = users.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
        if (employee.employmentStatus == EmploymentStatus.TERMINATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot change role of a terminated employee");
        }
        if (employee.role == request.role()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Employee already holds the requested role");
        }
        if (request.role() == AppRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Use Transfer Admin Access to grant administrator privileges");
        }
        if (actor.id.equals(employee.id) && request.role() != AppRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Administrators cannot demote their own account");
        }
        if (employee.role == AppRole.ADMIN
                && request.role() != AppRole.ADMIN
                && users.countByRoleAndEmploymentStatusNot(AppRole.ADMIN, EmploymentStatus.TERMINATED) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot demote the last active administrator");
        }

        AppRole previousRole = employee.role;
        employee.role = request.role();
        employee = users.save(employee);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("previousRole", previousRole.name());
        metadata.put("newRole", request.role().name());
        metadata.put("reason", request.reason().trim());
        metadata.put("actorUserId", actor.userId);
        audit("EMPLOYEE_ROLE_CHANGED", actor, employee.userId, metadata);
        enqueueRoleChangeEmail(actor, employee, previousRole, request.role(),
                noticePeriodPolicy.timestampNow().toString());
        return toDto(employee);
    }

    @Transactional
    public void retryDeactivation(UserAccount actor, String userId) {
        UserAccount employee = findEmployee(userId);
        if (employee.employmentStatus != EmploymentStatus.TERMINATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only former employees can be deactivated");
        }
        List<DeactivationOutbox> pendingOrFailed = outbox.findAllByUserIdAndStatus(employee.id, "FAILED");
        if (pendingOrFailed.isEmpty()) {
            pendingOrFailed = outbox.findAllByUserIdAndStatus(employee.id, "PENDING");
        }
        if (pendingOrFailed.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No failed or pending Keycloak deactivation is available");
        }
        for (DeactivationOutbox event : pendingOrFailed) {
            event.status = "PENDING";
            event.attempts = 0;
            event.lastError = null;
            event.lockedAt = null;
            event.lockedBy = null;
            event.nextAttemptAt = LocalDateTime.now();
            outbox.save(event);
        }
        audit("KEYCLOAK_DEACTIVATION_RETRIED", actor, employee.userId, Map.of("actorUserId", actor.userId));
    }

    @Transactional
    public void retryLifecycleNotifications(UserAccount actor, String userId) {
        UserAccount employee = findEmployee(userId);
        List<EmailDeliveryLog> failedLifecycleEmails = emailDeliveryLogs
                .findAllByRecipientUserIdOrderByIdDesc(employee.id).stream()
                .filter(log -> (log.emailType == EmailType.EMPLOYMENT_NOTICE_NOTIFICATION
                        || log.emailType == EmailType.EMPLOYMENT_TERMINATION_NOTIFICATION)
                        && log.deliveryStatus == EmailDeliveryStatus.FAILED)
                .toList();
        if (failedLifecycleEmails.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "No failed lifecycle notification is available for retry");
        }
        for (EmailDeliveryLog log : failedLifecycleEmails) {
            log.deliveryStatus = EmailDeliveryStatus.PENDING;
            log.attempts = 0;
            log.lastAttemptAt = null;
            log.lockedAt = null;
            log.failureReason = null;
            emailDeliveryLogs.save(log);
        }
        audit("LIFECYCLE_NOTIFICATION_RETRIED", actor, employee.userId,
                Map.of("actorUserId", actor.userId, "retryCount", failedLifecycleEmails.size()));
    }

    private UserAccount findEmployee(String userId) {
        return users.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
    }

    UserDto toDto(UserAccount user) {
        String deactivationStatus = outbox.findTopByUserIdOrderByIdDesc(user.id)
                .map(event -> event.status)
                .orElse(null);
        EmailDeliveryLog lastEmail = emailDeliveryLogs.findTopByRecipientUserIdOrderByIdDesc(user.id).orElse(null);
        return new UserDto(
                user.userId,
                user.keycloakSubject,
                user.name,
                user.email,
                user.role,
                user.employmentStatus,
                user.credentialStatus,
                user.noticePeriodStartedAt,
                user.noticeStartDate,
                user.expectedLastWorkingDate,
                user.noticePeriodReason,
                user.terminatedAt,
                user.terminationEffectiveDate,
                user.terminationReason,
                deactivationStatus,
                lastEmail != null ? lastEmail.deliveryStatus : null,
                lastEmail != null ? lastEmail.failureReason : null,
                lastEmail != null ? lastEmail.lastAttemptAt : null,
                user.createdAt,
                user.updatedAt);
    }

    private static EmailDeliveryDto toEmailDto(EmailDeliveryLog log) {
        return new EmailDeliveryDto(
                log.id,
                log.emailType,
                log.deliveryStatus,
                log.attempts,
                log.lastAttemptAt,
                log.sentAt,
                log.providerMessageId,
                log.failureReason);
    }

    private void enqueueLifecycleEmail(UserAccount employee, EmailType type, UserAccount actor) {
        String eventKey = (type == EmailType.EMPLOYMENT_NOTICE_NOTIFICATION
                ? "employment-notice:"
                : "employment-termination:") + employee.id;
        if (emailDeliveryLogs.findByEventKey(eventKey).isPresent()) {
            return;
        }
        EmailDeliveryLog log = new EmailDeliveryLog();
        log.recipientUserId = employee.id;
        log.recipientEmail = employee.email;
        log.emailType = type;
        log.deliveryStatus = EmailDeliveryStatus.PENDING;
        log.eventKey = eventKey;
        log.attempts = 0;
        log.initiatedBy = actor != null ? actor.id : null;
        emailDeliveryLogs.save(log);
    }

    private void enqueueRoleChangeEmail(
            UserAccount actor, UserAccount employee, AppRole previousRole, AppRole newRole, String effectiveAt) {
        EmailDeliveryLog log = new EmailDeliveryLog();
        log.recipientUserId = employee.id;
        log.recipientEmail = employee.email;
        log.emailType = EmailType.ROLE_CHANGE_NOTIFICATION;
        log.deliveryStatus = EmailDeliveryStatus.PENDING;
        log.eventKey = "employee-role-change:" + employee.id + ":" + UUID.randomUUID();
        log.attempts = 0;
        log.initiatedBy = actor.id;
        log.metadata = Map.of(
                "previousRole", previousRole.name(),
                "newRole", newRole.name(),
                "effectiveAt", effectiveAt);
        emailDeliveryLogs.save(log);
    }

    private void audit(String action, UserAccount actor, String targetId, Map<String, Object> metadata) {
        AuditLog log = new AuditLog();
        log.actor = actor;
        log.action = action;
        log.targetType = "USER";
        log.targetId = targetId;
        log.correlationId = UUID.randomUUID().toString();
        log.metadata = metadata;
        auditLogs.save(log);
    }

    private record TerminationOutcome(UserAccount employee, DeactivationOutbox outboxEvent) {
    }
}
