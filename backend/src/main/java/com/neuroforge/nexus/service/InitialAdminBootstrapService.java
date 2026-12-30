package com.neuroforge.nexus.service;

import com.neuroforge.nexus.util.TrailingSlash;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.InitialAdminRegistration;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.InitialAdminRegistrationRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class InitialAdminBootstrapService {
    private static final Logger logger = LoggerFactory.getLogger(InitialAdminBootstrapService.class);
    private static final int PASSWORD_SETUP_LIFESPAN_SECONDS = 24 * 60 * 60;

    private final UserRepository users;
    private final InitialAdminRegistrationRepository adminLock;
    private final IdentityService identity;
    private final KeycloakAdminClient keycloak;
    private final TransactionTemplate transactionTemplate;
    private final String initialAdminEmail;
    private final String initialAdminName;
    private final String existingInitialAdminSubject;
    private final String publicClientId;
    private final String frontendUrl;

    public InitialAdminBootstrapService(
            UserRepository users,
            InitialAdminRegistrationRepository adminLock,
            IdentityService identity,
            KeycloakAdminClient keycloak,
            PlatformTransactionManager transactionManager,
            @Value("${initial.admin.email:}") String initialAdminEmail,
            @Value("${initial.admin.name:Initial Administrator}") String initialAdminName,
            @Value("${initial.admin.existing-keycloak-subject:}") String existingInitialAdminSubject,
            @Value("${keycloak.public-client-id:neuroforge-client}") String publicClientId,
            @Value("${app.frontend-url:http://localhost:4200}") String frontendUrl) {
        this.users = users;
        this.adminLock = adminLock;
        this.identity = identity;
        this.keycloak = keycloak;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.initialAdminEmail = initialAdminEmail.trim().toLowerCase(Locale.ROOT);
        this.initialAdminName = initialAdminName.trim();
        this.existingInitialAdminSubject = existingInitialAdminSubject.trim();
        this.publicClientId = publicClientId;
        this.frontendUrl = TrailingSlash.remove(frontendUrl);
    }

    public UserAccount bootstrapInitialAdmin() {
        if (initialAdminEmail.isBlank()) {
            throw new IllegalStateException(
                    "INITIAL_ADMIN_EMAIL must be configured for initial administrator bootstrap");
        }

        return transactionTemplate.execute(status -> {
            InitialAdminRegistration lockRow = adminLock.lockSingleton()
                    .orElseThrow(() -> new IllegalStateException("Administrator coordination row is missing"));

            Optional<UserAccount> existingAdmin = users.findFirstByRoleOrderByIdAsc(AppRole.ADMIN);
            if (existingAdmin.isPresent()) {
                return reconcileExistingDatabaseAdmin(existingAdmin.get(), lockRow);
            }

            KeycloakAdminClient.ProvisionedAdmin provisioned = keycloak.provisionOrAdoptInitialAdmin(
                    initialAdminEmail,
                    initialAdminName,
                    existingInitialAdminSubject);

            if (users.findByKeycloakSubject(provisioned.subject()).isPresent()
                    || users.findByEmailIgnoreCase(initialAdminEmail).isPresent()) {
                throw new IllegalStateException(
                        "An existing non-administrator account already uses the initial administrator identity");
            }

            String userId = IdentityService.ADMIN_APPLICATION_ID;
            if (!provisioned.adoptedExistingIdentity()) {
                keycloak.ensureUsername(provisioned.subject(), userId);
                keycloak.sendExecuteActionsEmail(
                        provisioned.subject(),
                        List.of("UPDATE_PASSWORD"),
                        PASSWORD_SETUP_LIFESPAN_SECONDS,
                        publicClientId,
                        frontendUrl + "/login");
            }

            UserAccount admin = new UserAccount();
            admin.keycloakSubject = provisioned.subject();
            admin.email = initialAdminEmail;
            admin.name = provisioned.displayName();
            admin.role = AppRole.ADMIN;
            admin.employmentStatus = EmploymentStatus.ACTIVE;
            admin.credentialStatus = CredentialStatus.ACTIVE;
            admin.userId = userId;
            admin = users.saveAndFlush(admin);

            markBootstrapCompleted(lockRow, provisioned.subject());
            identity.audit(
                    "INITIAL_ADMIN_PROVISIONED",
                    admin,
                    Map.of(
                            "role", AppRole.ADMIN.name(),
                            "adoptedExistingIdentity", provisioned.adoptedExistingIdentity()));
            logger.info(
                    "Initial administrator provisioned: userId={} adoptedExistingIdentity={}",
                    admin.userId,
                    provisioned.adoptedExistingIdentity());
            return admin;
        });
    }

    private UserAccount reconcileExistingDatabaseAdmin(UserAccount admin, InitialAdminRegistration lockRow) {
        boolean matchesConfiguredInitialAdmin = (!existingInitialAdminSubject.isBlank()
                && existingInitialAdminSubject.equals(admin.keycloakSubject))
                || (existingInitialAdminSubject.isBlank()
                && initialAdminEmail.equalsIgnoreCase(admin.email));

        if (matchesConfiguredInitialAdmin) {
            boolean updated = false;
            if (!IdentityService.ADMIN_APPLICATION_ID.equals(admin.userId)) {
                admin.userId = IdentityService.ADMIN_APPLICATION_ID;
                updated = true;
            }
            if (admin.employmentStatus != EmploymentStatus.ACTIVE) {
                admin.employmentStatus = EmploymentStatus.ACTIVE;
                updated = true;
            }
            if (admin.credentialStatus != CredentialStatus.ACTIVE) {
                admin.credentialStatus = CredentialStatus.ACTIVE;
                updated = true;
            }
            if (updated) {
                admin = users.saveAndFlush(admin);
            }
        }
        markBootstrapCompleted(lockRow, admin.keycloakSubject);
        logger.info("Administrator account already present: userId={}", admin.userId);
        return admin;
    }

    private void markBootstrapCompleted(InitialAdminRegistration lockRow, String keycloakSubject) {
        boolean needsSave = !"COMPLETED".equals(lockRow.status)
                || !initialAdminEmail.equals(lockRow.authorizedEmail)
                || !keycloakSubject.equals(lockRow.keycloakSubject)
                || lockRow.completedAt == null;
        if (!needsSave) {
            return;
        }
        lockRow.authorizedEmail = initialAdminEmail;
        lockRow.status = "COMPLETED";
        lockRow.keycloakSubject = keycloakSubject;
        if (lockRow.completedAt == null) {
            lockRow.completedAt = LocalDateTime.now();
        }
        lockRow.processingUntil = null;
        adminLock.save(lockRow);
    }
}
