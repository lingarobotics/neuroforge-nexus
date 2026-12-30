package com.neuroforge.nexus.cicd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.cicd.domain.CicdEnums.GitHubInstallationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.GitHubAppInstallation;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.integration.github.GitHubApiClient;
import com.neuroforge.nexus.cicd.integration.github.GitHubIntegrationService;
import com.neuroforge.nexus.cicd.repository.GitHubAppInstallationRepository;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:m3ghinstall;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=",
        "spring.flyway.enabled=false",
        "admin-transfer.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "cicd.credential-encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "kafka.task-events.enabled=false"
})
@Transactional
class GitHubInstallationCallbackTest {

    @Autowired private UserRepository users;
    @Autowired private ProviderConnectionService connectionService;
    @Autowired private GitHubIntegrationService gitHubService;
    @Autowired private GitHubAppInstallationRepository installationRepo;
    @Autowired private JdbcTemplate jdbcTemplate;

    @MockitoBean private GitHubApiClient gitHubApiClient;

    private UserAccount admin;
    private ProviderConnection ghConn;

    @BeforeEach
    void setUp() {
        admin = new UserAccount();
        admin.userId = "ADM-GH-" + UUID.randomUUID().toString().substring(0, 6);
        admin.email = admin.userId.toLowerCase() + "@neuroforge.test";
        admin.name = "GitHub Admin";
        admin.role = AppRole.ADMIN;
        admin.employmentStatus = EmploymentStatus.ACTIVE;
        admin.credentialStatus = CredentialStatus.ACTIVE;
        admin.keycloakSubject = "sub-" + admin.userId;
        admin = users.save(admin);

        ghConn = connectionService.register(
                admin,
                "gh-app-" + UUID.randomUUID().toString().substring(0, 6),
                ProviderType.GITHUB_APP,
                "https://api.github.com",
                "GITHUB_APP",
                "123456",
                "-----BEGIN PRIVATE KEY-----\nTEST\n-----END PRIVATE KEY-----",
                "whsec-test",
                false);
    }

    @Test
    void callbackPersistsInstallationAndDuplicateCallbackIsIdempotent() {
        when(gitHubApiClient.getInstallation(anyString(), anyString(), anyString(), anyLong()))
                .thenReturn(Map.of(
                        "account", Map.of("login", "neuroforge-org", "type", "Organization"),
                        "repository_selection", "selected",
                        "permissions", Map.of("actions", "write", "contents", "read", "metadata", "read")));

        var init = gitHubService.initiateInstallation(admin, ghConn.id);
        String state = init.installation().stateToken;

        GitHubAppInstallation completed = gitHubService.handleCallback(admin, state, 987654L, "install");
        assertEquals(987654L, completed.installationId);
        assertEquals("neuroforge-org", completed.accountLogin);
        assertEquals("Organization", completed.accountType);
        assertEquals("selected", completed.repositorySelection);
        assertEquals(GitHubInstallationStatus.PENDING_APPROVAL, completed.lifecycleStatus);

        GitHubAppInstallation active = gitHubService.approveInstallation(admin, completed.id);
        assertEquals(GitHubInstallationStatus.ACTIVE, active.lifecycleStatus);

        // Duplicate callback with same installationId must be idempotent and must NOT downgrade ACTIVE
        GitHubAppInstallation duplicate = gitHubService.handleCallback(admin, state, 987654L, "install");
        assertEquals(GitHubInstallationStatus.ACTIVE, duplicate.lifecycleStatus);
        assertEquals(987654L, duplicate.installationId);

        // Replay with same stateToken but DIFFERENT installationId against ACTIVE must return 409 Conflict
        ResponseStatusException activeDiffId = assertThrows(ResponseStatusException.class,
                () -> gitHubService.handleCallback(admin, state, 111222L, "install"));
        assertEquals(HttpStatus.CONFLICT, activeDiffId.getStatusCode());
        assertEquals(987654L, installationRepo.findById(completed.id).orElseThrow().installationId);
        assertEquals(GitHubInstallationStatus.ACTIVE, installationRepo.findById(completed.id).orElseThrow().lifecycleStatus);

        verify(gitHubApiClient, times(1)).getInstallation(anyString(), anyString(), anyString(), anyLong());
    }

    @Test
    void callbackReplayWithDifferentInstallationIdOnPendingApprovalReturnsConflict() {
        when(gitHubApiClient.getInstallation(anyString(), anyString(), anyString(), anyLong()))
                .thenReturn(Map.of(
                        "account", Map.of("login", "neuroforge-org", "type", "Organization"),
                        "repository_selection", "all",
                        "permissions", Map.of("actions", "write", "contents", "read", "metadata", "read")));

        var init = gitHubService.initiateInstallation(admin, ghConn.id);
        String state = init.installation().stateToken;

        GitHubAppInstallation pending = gitHubService.handleCallback(admin, state, 444555L, "install");
        assertEquals(GitHubInstallationStatus.PENDING_APPROVAL, pending.lifecycleStatus);

        ResponseStatusException replayDiff = assertThrows(ResponseStatusException.class,
                () -> gitHubService.handleCallback(admin, state, 999888L, "install"));
        assertEquals(HttpStatus.CONFLICT, replayDiff.getStatusCode());

        GitHubAppInstallation reloaded = installationRepo.findById(pending.id).orElseThrow();
        assertEquals(444555L, reloaded.installationId);
        assertEquals(GitHubInstallationStatus.PENDING_APPROVAL, reloaded.lifecycleStatus);
    }

    @Test
    void callbackRejectsInvalidExpiredCancelledAndMissingInstallationId() {
        var init = gitHubService.initiateInstallation(admin, ghConn.id);
        String state = init.installation().stateToken;

        ResponseStatusException invalidState = assertThrows(ResponseStatusException.class,
                () -> gitHubService.handleCallback(admin, "nonexistent-state", 111L, "install"));
        assertEquals(HttpStatus.NOT_FOUND, invalidState.getStatusCode());

        ResponseStatusException missingId = assertThrows(ResponseStatusException.class,
                () -> gitHubService.handleCallback(admin, state, null, "install"));
        assertEquals(HttpStatus.BAD_REQUEST, missingId.getStatusCode());

        ResponseStatusException cancelled = assertThrows(ResponseStatusException.class,
                () -> gitHubService.handleCallback(admin, state, 111L, "cancel"));
        assertEquals(HttpStatus.BAD_REQUEST, cancelled.getStatusCode());
    }

    @Test
    void expiredStateTokenAndDisconnectedInstallationAreRejected() {
        var init = gitHubService.initiateInstallation(admin, ghConn.id);
        String state = init.installation().stateToken;
        init.installation().createdAt = LocalDateTime.now().minusMinutes(31);
        installationRepo.saveAndFlush(init.installation());

        ResponseStatusException expired = assertThrows(ResponseStatusException.class,
                () -> gitHubService.handleCallback(admin, state, 222L, "install"));
        assertEquals(HttpStatus.GONE, expired.getStatusCode());

        var init2 = gitHubService.initiateInstallation(admin, ghConn.id);
        GitHubAppInstallation disconnected = gitHubService.disconnectInstallation(admin, init2.installation().id);
        assertEquals(GitHubInstallationStatus.REVOKED, disconnected.lifecycleStatus);

        ResponseStatusException revoked = assertThrows(ResponseStatusException.class,
                () -> gitHubService.handleCallback(admin, init2.installation().stateToken, 333L, "install"));
        assertEquals(HttpStatus.CONFLICT, revoked.getStatusCode());
    }
}
