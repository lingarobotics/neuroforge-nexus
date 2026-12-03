package com.neuroforge.nexus.service;

import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

@Component
public class IdentityUsernameSyncWorker {
    private static final Logger logger = LoggerFactory.getLogger(IdentityUsernameSyncWorker.class);

    private final UserRepository users;
    private final KeycloakAdminClient keycloak;
    private final String existingInitialAdminSubject;

    public IdentityUsernameSyncWorker(
            UserRepository users,
            KeycloakAdminClient keycloak,
            @Value("${initial.admin.existing-keycloak-subject:}") String existingInitialAdminSubject) {
        this.users = users;
        this.keycloak = keycloak;
        this.existingInitialAdminSubject =
                existingInitialAdminSubject == null ? "" : existingInitialAdminSubject.trim();
    }

    @Scheduled(
            initialDelayString = "${keycloak.username-sync.initial-delay-ms:10000}",
            fixedDelayString = "${keycloak.username-sync.interval-ms:300000}")
    public void synchronizeEmployeeLoginNames() {
        users.findAllByEmploymentStatusNotOrderByIdAsc(EmploymentStatus.TERMINATED)
                .forEach(employee -> {
                    if (!existingInitialAdminSubject.isBlank()
                            && existingInitialAdminSubject.equals(employee.keycloakSubject)) {
                        return;
                    }
                    try {
                        keycloak.ensureUsername(employee.keycloakSubject, employee.userId);
                    } catch (RestClientException | IllegalStateException exception) {
                        logger.warn("Unable to synchronize Keycloak login ID for userId={}",
                                employee.userId, exception);
                    }
                });
    }
}
