package com.neuroforge.nexus.service;

import com.neuroforge.nexus.api.ApiModels.AdminTransferRequestDto;
import com.neuroforge.nexus.api.ApiModels.AdminTransferRegistrationRequest;
import com.neuroforge.nexus.domain.AdminTransferRequest;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.AuditLog;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.email.EmailDeliveryLog;
import com.neuroforge.nexus.email.EmailDeliveryLogRepository;
import com.neuroforge.nexus.email.EmailDeliveryStatus;
import com.neuroforge.nexus.email.EmailType;
import com.neuroforge.nexus.repository.AdminTransferRequestRepository;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.InitialAdminRegistrationRepository;
import com.neuroforge.nexus.repository.UserRepository;
import com.neuroforge.nexus.util.TrailingSlash;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class AdminTransferService {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AdminTransferRequestRepository requests;
    private final InitialAdminRegistrationRepository adminLock;
    private final UserRepository users;
    private final EmailDeliveryLogRepository emailLogs;
    private final AuditLogRepository auditLogs;
    private final IdentityService identity;
    private final KeycloakAdminClient keycloak;
    private final AdminTransferTokenCipher tokenCipher;
    private final Clock clock;
    private final String frontendUrl;
    private final String publicClientId;

    public AdminTransferService(
            AdminTransferRequestRepository requests,
            InitialAdminRegistrationRepository adminLock,
            UserRepository users,
            EmailDeliveryLogRepository emailLogs,
            AuditLogRepository auditLogs,
            IdentityService identity,
            KeycloakAdminClient keycloak,
            AdminTransferTokenCipher tokenCipher,
            Clock clock,
            @Value("${app.frontend-url:http://localhost:4200}") String frontendUrl,
            @Value("${keycloak.public-client-id:neuroforge-client}") String publicClientId) {
        this.requests = requests;
        this.adminLock = adminLock;
        this.users = users;
        this.emailLogs = emailLogs;
        this.auditLogs = auditLogs;
        this.identity = identity;
        this.keycloak = keycloak;
        this.tokenCipher = tokenCipher;
        this.clock = clock;
        this.frontendUrl = TrailingSlash.remove(frontendUrl);
        this.publicClientId = publicClientId;
    }

    @Transactional
    public AdminTransferRequestDto requestTransfer(UserAccount authenticatedAdmin, String rawEmail) {
        adminLock.lockSingleton()
                .orElseThrow(() -> new IllegalStateException("Administrator coordination row is missing"));

        UserAccount admin = users.findByUserIdForUpdate(authenticatedAdmin.userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Administrator account not found"));

        requireActiveAdmin(admin);

        String email = rawEmail.trim().toLowerCase(java.util.Locale.ROOT);

        if (email.equals(admin.email)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Administrator access cannot be transferred to the current administrator");
        }

        LocalDateTime now = LocalDateTime.now(clock);

        requests.findFirstByStatusOrderByCreatedAtDesc("PENDING").ifPresent(pending -> {
            if (pending.expiresAt.isAfter(now)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "An administrator access transfer is already pending");
            }

            pending.status = "EXPIRED";
            requests.save(pending);
        });

        String token = newToken();

        AdminTransferRequest transfer = new AdminTransferRequest();
        transfer.tokenHash = hash(token);
        transfer.recipientEmail = email;
        transfer.initiatedBy = admin;
        transfer.expiresAt = now.plusHours(24);
        transfer = requests.saveAndFlush(transfer);

        EmailDeliveryLog invitation = new EmailDeliveryLog();
        invitation.recipientEmail = email;
        invitation.emailType = EmailType.ADMIN_TRANSFER_INVITATION;
        invitation.deliveryStatus = EmailDeliveryStatus.PENDING;
        invitation.eventKey = "admin-transfer-invitation:" + transfer.id;
        invitation.attempts = 0;
        invitation.initiatedBy = admin.id;
        invitation.metadata = Map.of(
                "encryptedRegistrationUrl",
                tokenCipher.encrypt(frontendUrl + "/register-admin?transferToken=" + token));

        emailLogs.save(invitation);

        audit(
                "ADMIN_ACCESS_TRANSFER_INITIATED",
                admin,
                email,
                Map.of(
                        "transferRequestId", transfer.id,
                        "expiresAt", transfer.expiresAt.toString()));

        return toDto(transfer);
    }

    public void registerRecipient(AdminTransferRegistrationRequest registration) {
        AdminTransferRequest transfer = validInvitation(
                registration.token(),
                registration.email());

        String subject;
        try {
            subject = keycloak.createTransferUser(
                    registration.name().trim(),
                    transfer.recipientEmail,
                    transfer.id);
        } catch (org.springframework.web.client.RestClientResponseException exception) {
            if (exception.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                subject = keycloak.findPendingTransferUser(transfer.recipientEmail, transfer.id)
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "An account already exists; sign in with the invited email to complete the transfer"));
            } else {
                throw exception;
            }
        }

        long remainingSeconds = Duration.between(
                clock.instant(), transfer.expiresAt.toInstant(ZoneOffset.UTC)).getSeconds();
        if (remainingSeconds <= 0) {
            throw invalidInvitation();
        }
        String redirectUri = UriComponentsBuilder
                .fromUriString(frontendUrl + "/register-admin")
                .queryParam("transferToken", registration.token())
                .build()
                .encode()
                .toUriString();
        keycloak.sendExecuteActionsEmail(
                subject,
                List.of("UPDATE_PASSWORD"),
                (int) remainingSeconds,
                publicClientId,
                redirectUri);
    }

    @Transactional
    public void completeTransfer(String rawToken, Jwt recipientToken) {
        adminLock.lockSingleton()
                .orElseThrow(() -> new IllegalStateException(
                        "Administrator coordination row is missing"));

        String tokenHash = hash(rawToken);

        // Fetch the initiating administrator with the transfer to avoid
        // accessing the identifier of an uninitialized lazy proxy.
        AdminTransferRequest transfer = requests
                .findByTokenHashWithInitiatedByForUpdate(tokenHash)
                .orElseThrow(AdminTransferService::invalidInvitation);

        LocalDateTime now = LocalDateTime.now(clock);

        if (!"PENDING".equals(transfer.status) || !transfer.expiresAt.isAfter(now)) {
            throw invalidInvitation();
        }

        String email = normalizedEmail(recipientToken.getClaimAsString("email"));

        if (!transfer.recipientEmail.equals(email)) {
            throw invalidInvitation();
        }

        UserAccount outgoingAdmin = users.findByIdForUpdate(transfer.initiatedBy.id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "The initiating administrator is no longer available"));

        requireActiveAdmin(outgoingAdmin);

        UserAccount recipient = users.findByKeycloakSubjectForUpdate(
                recipientToken.getSubject()).orElse(null);

        if (recipient == null) {
            recipient = createRecipientAccount(recipientToken, email);
        }

        if (recipient.id.equals(outgoingAdmin.id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Administrator access cannot be transferred to the current administrator");
        }

        if (recipient.employmentStatus != EmploymentStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only an ACTIVE employee can receive administrator access");
        }

        if (recipient.role == AppRole.ADMIN) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The invited recipient already has administrator access");
        }

        if (!recipient.email.equalsIgnoreCase(email)) {
            throw invalidInvitation();
        }

        AppRole previousRole = recipient.role;

        outgoingAdmin.role = AppRole.DEVELOPER;

        if (outgoingAdmin.userId == null
                || !outgoingAdmin.userId.startsWith("EMPLOYEE_")) {
            outgoingAdmin.userId = identity.nextEmployeeApplicationId();
        }

        users.saveAndFlush(outgoingAdmin);

        recipient.role = AppRole.ADMIN;
        recipient.userId = IdentityService.ADMIN_APPLICATION_ID;

        users.saveAndFlush(recipient);

        transfer.status = "COMPLETED";
        transfer.recipient = recipient;
        transfer.completedAt = now;

        requests.save(transfer);

        String effectiveAt = OffsetDateTime.now(clock).toString();

        enqueueTransferNotice(
                outgoingAdmin,
                AppRole.ADMIN,
                AppRole.DEVELOPER,
                effectiveAt);

        enqueueTransferNotice(
                recipient,
                previousRole,
                AppRole.ADMIN,
                effectiveAt);

        audit(
                "ADMIN_ACCESS_TRANSFERRED",
                outgoingAdmin,
                recipient.userId,
                Map.of(
                        "transferRequestId", transfer.id,
                        "previousAdminUserId", outgoingAdmin.userId,
                        "newAdminUserId", recipient.userId,
                        "previousRecipientRole", previousRole.name(),
                        "effectiveAt", effectiveAt));
    }

    private UserAccount createRecipientAccount(Jwt token, String email) {
        UserAccount recipient = new UserAccount();

        recipient.keycloakSubject = token.getSubject();
        recipient.email = email;
        recipient.name = token.getClaimAsString("name");

        if (recipient.name == null || recipient.name.isBlank()) {
            recipient.name = token.getClaimAsString("preferred_username");
        }

        if (recipient.name == null || recipient.name.isBlank()) {
            recipient.name = email;
        }

        recipient.role = AppRole.DEVELOPER;
        recipient.employmentStatus = EmploymentStatus.ACTIVE;
        recipient.credentialStatus =
                com.neuroforge.nexus.domain.CredentialStatus.ACTIVE;
        recipient.userId = identity.nextEmployeeApplicationId();

        return users.saveAndFlush(recipient);
    }

    private void enqueueTransferNotice(
            UserAccount recipient,
            AppRole previousRole,
            AppRole newRole,
            String effectiveAt) {

        EmailDeliveryLog log = new EmailDeliveryLog();

        log.recipientUserId = recipient.id;
        log.recipientEmail = recipient.email;
        log.emailType = EmailType.ADMIN_ACCESS_TRANSFERRED;
        log.deliveryStatus = EmailDeliveryStatus.PENDING;
        log.eventKey = "admin-access-transferred:"
                + recipient.id + ":" + UUID.randomUUID();
        log.attempts = 0;

        log.metadata = Map.of(
                "previousRole", previousRole.name(),
                "newRole", newRole.name(),
                "effectiveAt", effectiveAt);

        emailLogs.save(log);
    }

    private AdminTransferRequest validInvitation(String rawToken, String rawEmail) {
        AdminTransferRequest transfer = requests.findByTokenHash(hash(rawToken))
                .orElseThrow(AdminTransferService::invalidInvitation);

        if (!"PENDING".equals(transfer.status)
                || !transfer.expiresAt.isAfter(LocalDateTime.now(clock))
                || !transfer.recipientEmail.equals(normalizedEmail(rawEmail))) {
            throw invalidInvitation();
        }

        return transfer;
    }

    private static void requireActiveAdmin(UserAccount admin) {
        if (admin.role != AppRole.ADMIN
                || admin.employmentStatus != EmploymentStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "An active administrator is required");
        }
    }

    private void audit(
            String action,
            UserAccount actor,
            String targetId,
            Map<String, Object> metadata) {

        AuditLog log = new AuditLog();

        log.actor = actor;
        log.action = action;
        log.targetType = "ADMIN_ACCESS";
        log.targetId = targetId;
        log.correlationId = UUID.randomUUID().toString();
        log.metadata = metadata;

        auditLogs.save(log);
    }

    private static AdminTransferRequestDto toDto(AdminTransferRequest request) {
        return new AdminTransferRequestDto(
                request.recipientEmail,
                request.status,
                request.expiresAt);
    }

    private static String normalizedEmail(String email) {
        return email == null
                ? ""
                : email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));

            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 is not available",
                    exception);
        }
    }

    private static ResponseStatusException invalidInvitation() {
        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "The administrator invitation is invalid or expired");
    }
}
