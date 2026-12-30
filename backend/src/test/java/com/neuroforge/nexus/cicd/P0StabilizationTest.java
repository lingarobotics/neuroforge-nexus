package com.neuroforge.nexus.cicd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.cicd.domain.CicdBuild;
import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DispatchStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import com.neuroforge.nexus.cicd.domain.CicdEnums.GitHubInstallationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.HealthStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.PipelineApprovalStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.WebhookProcessingStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.WebhookProviderType;
import com.neuroforge.nexus.cicd.domain.CicdWebhookEvent;
import com.neuroforge.nexus.cicd.domain.GitHubAppInstallation;
import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.integration.github.GitHubApiClient;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import com.neuroforge.nexus.cicd.repository.CicdBuildRepository;
import com.neuroforge.nexus.cicd.repository.CicdWebhookEventRepository;
import com.neuroforge.nexus.cicd.repository.GitHubAppInstallationRepository;
import com.neuroforge.nexus.cicd.repository.PipelineConfigurationRepository;
import com.neuroforge.nexus.cicd.repository.RepositoryIntegrationRepository;
import com.neuroforge.nexus.cicd.service.BuildExecutionService;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.neuroforge.nexus.cicd.service.WebhookProcessingService;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.ProjectRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:m3p0stab;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=",
        "spring.flyway.enabled=false",
        "admin-transfer.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "cicd.credential-encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "cicd.github-webhook-secret=test-webhook-secret",
        "kafka.task-events.enabled=false"
})
class P0StabilizationTest {

    @Autowired private WebhookProcessingService webhookService;
    @Autowired private CicdWebhookEventRepository webhookRepo;
    @Autowired private ProviderConnectionService connectionService;
    @Autowired private BuildExecutionService buildService;
    @Autowired private UserRepository users;
    @Autowired private ProjectRepository projects;
    @Autowired private GitHubAppInstallationRepository installationRepo;
    @Autowired private RepositoryIntegrationRepository repoIntegrationRepo;
    @Autowired private PipelineConfigurationRepository pipelineRepo;
    @Autowired private CicdBuildRepository buildRepo;
    @Autowired private CicdBuildAttemptRepository attemptRepo;

    @MockitoBean private GitHubApiClient gitHubApiClient;

    @Test
    void rejectedWebhookEventPersistsDespite401Exception() {
        String deliveryId = "deliv-invalid-" + UUID.randomUUID();
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> webhookService.processGitHubWebhook(
                        deliveryId, "workflow_run", "sha256=deadbeef", "{\"action\":\"completed\"}"));
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());

        CicdWebhookEvent saved = webhookRepo
                .findByProviderTypeAndDeliveryId(WebhookProviderType.GITHUB_ACTIONS, deliveryId)
                .orElseThrow();
        assertEquals(WebhookProcessingStatus.REJECTED, saved.processingStatus);
        assertFalse(saved.signatureValid);
    }

    private PipelineConfiguration githubPipeline(UserAccount admin) {
        Project project = new Project();
        project.name = "P0 Project " + UUID.randomUUID().toString().substring(0, 6);
        project.status = "ACTIVE";
        project.owner = admin;
        project = projects.save(project);

        ProviderConnection conn = connectionService.register(
                admin, "gh-p0-" + UUID.randomUUID().toString().substring(0, 6),
                ProviderType.GITHUB_APP, "https://api.github.com", "GITHUB_APP",
                "12345", "-----BEGIN PRIVATE KEY-----\nTEST\n-----END PRIVATE KEY-----", "sec", false);

        GitHubAppInstallation inst = new GitHubAppInstallation();
        inst.connection = conn;
        inst.installationId = Math.abs(UUID.randomUUID().getMostSignificantBits()) % 100000000L + 1L;
        inst.accountLogin = "lingarobotics";
        inst.stateToken = UUID.randomUUID().toString();
        inst.lifecycleStatus = GitHubInstallationStatus.ACTIVE;
        inst.initiatedBy = admin;
        inst = installationRepo.save(inst);

        RepositoryIntegration repo = new RepositoryIntegration();
        repo.project = project;
        repo.providerType = com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryProviderType.GITHUB;
        repo.githubInstallation = inst;
        repo.externalRepoId = "ext-" + UUID.randomUUID().toString().substring(0, 6);
        repo.ownerName = "lingarobotics";
        repo.repoName = "learning-insights-lgc";
        repo.fullName = "lingarobotics/learning-insights-lgc";
        repo.htmlUrl = "https://github.com/lingarobotics/learning-insights-lgc";
        repo.defaultBranch = "main";
        repo.registeredBy = admin;
        repo.responsibleEmployee = admin;
        repo.pmOwner = admin;
        repo = repoIntegrationRepo.save(repo);

        PipelineConfiguration pipeline = new PipelineConfiguration();
        pipeline.project = project;
        pipeline.repositoryIntegration = repo;
        pipeline.name = "P0 Pipeline";
        pipeline.executionProvider = ExecutionProvider.GITHUB_ACTIONS;
        pipeline.workflowOrJobIdentifier = ".github/workflows/ci.yml";
        pipeline.branch = "main";
        pipeline.approvalStatus = PipelineApprovalStatus.APPROVED;
        pipeline.enabled = true;
        pipeline.configuredBy = admin;
        pipeline = pipelineRepo.save(pipeline);

        when(gitHubApiClient.createInstallationAccessToken(anyString(), anyString(), anyString(), anyLong()))
                .thenReturn("tok-1");
        return pipeline;
    }

    private Map<String, Object> run(PipelineConfiguration pipeline, long id, String uuid) {
        return Map.of("id", id, "display_title", "NeuroForge " + uuid, "name", "Static CI",
                "repository", Map.of("id", pipeline.repositoryIntegration.externalRepoId),
                "event", "workflow_dispatch", "head_branch", "main", "path", ".github/workflows/ci.yml",
                "run_attempt", 1, "status", "completed", "conclusion", "success");
    }

    @Test
    void reconcileGitHubAttemptRecoversUniqueMatchAndSkipsAmbiguousOrMissing() {
        var admin = createAdmin();
        var pipeline = githubPipeline(admin);
        var attempt = buildService.triggerBuild(admin, pipeline.id, null, Map.of("neuroforge_correlation_uuid", "override"));
        assertEquals(DispatchStatus.DISPATCHED, attempt.dispatchStatus());
        assertNull(attempt.githubRunId());
        var first = run(pipeline, 303L, attempt.correlationUuid());
        var second = run(pipeline, 304L, attempt.correlationUuid());
        var unrelated = run(pipeline, 305L, UUID.randomUUID().toString());
        when(gitHubApiClient.listWorkflowRuns(anyString(), eq("tok-1"), eq("lingarobotics"),
                eq("learning-insights-lgc"), eq(".github/workflows/ci.yml"), eq("main"), any()))
                .thenReturn(List.of()).thenReturn(List.of(unrelated)).thenReturn(List.of(first, second))
                .thenReturn(List.of(first, unrelated));
        for (int i = 0; i < 3; i++) {
            var ex = assertThrows(ResponseStatusException.class, () -> buildService.reconcileAttempt(admin, attempt.id()));
            assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
            var saved = attemptRepo.findById(attempt.id()).orElseThrow();
            assertNull(saved.githubRunId);
            assertNull(saved.lastReconciledAt);
            assertEquals(BuildStatus.QUEUED, saved.status);
        }
        when(gitHubApiClient.getWorkflowRun(anyString(), anyString(), anyString(), anyString(), eq(303L)))
                .thenReturn(first);
        var recovered = buildService.reconcileAttempt(admin, attempt.id());
        assertEquals(303L, recovered.githubRunId());
        assertEquals(1, recovered.githubRunAttempt());
        assertEquals(BuildStatus.SUCCEEDED, recovered.status());
        assertEquals(BuildStatus.SUCCEEDED, buildRepo.findById(attempt.buildId()).orElseThrow().status);
        var repeated = buildService.reconcileAttempt(admin, attempt.id());
        assertEquals(recovered.status(), repeated.status());
        verify(gitHubApiClient).getWorkflowRun(anyString(), anyString(), anyString(), anyString(), eq(303L));
        verify(gitHubApiClient).dispatchWorkflow(anyString(), anyString(), anyString(), anyString(), anyString(),
                eq("main"), eq(Map.of("neuroforge_correlation_uuid", attempt.correlationUuid())));
    }

    @Test
    void refusesAlreadyClaimedRunAndProcessesOnlyBoundVerifiedWebhook() throws Exception {
        var admin = createAdmin();
        var pipeline = githubPipeline(admin);
        when(gitHubApiClient.dispatchWorkflow(anyString(), anyString(), anyString(), anyString(), anyString(),
                anyString(), any())).thenReturn(Map.of("workflow_run_id", 710L)).thenReturn(null);
        var owner = buildService.triggerBuild(admin, pipeline.id, null, Map.of());
        var other = buildService.triggerBuild(admin, pipeline.id, null, Map.of());
        var wrong = run(pipeline, 710L, other.correlationUuid());
        when(gitHubApiClient.listWorkflowRuns(anyString(), anyString(), anyString(), anyString(), anyString(),
                anyString(), any())).thenReturn(List.of(wrong));
        when(gitHubApiClient.getWorkflowRun(anyString(), anyString(), anyString(), anyString(), eq(710L)))
                .thenReturn(wrong);
        assertThrows(ResponseStatusException.class, () -> buildService.reconcileAttempt(admin, other.id()));
        assertNull(attemptRepo.findById(other.id()).orElseThrow().githubRunId);
        assertEquals(WebhookProcessingStatus.IGNORED, delivery(wrong));
        assertEquals(WebhookProcessingStatus.IGNORED, delivery(run(pipeline, 711L, other.correlationUuid())));
        assertEquals(WebhookProcessingStatus.PROCESSED, delivery(run(pipeline, 710L, owner.correlationUuid())));
        assertEquals(BuildStatus.SUCCEEDED, attemptRepo.findById(owner.id()).orElseThrow().status);
        assertEquals(BuildStatus.QUEUED, attemptRepo.findById(other.id()).orElseThrow().status);
    }

    private WebhookProcessingStatus delivery(Map<String, Object> run) throws Exception {
        var body = new tools.jackson.databind.ObjectMapper().writeValueAsString(
                Map.of("workflow_run", run, "repository", run.get("repository")));
        var mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec("sec".getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
        var signature = java.util.HexFormat.of().formatHex(mac.doFinal(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        return webhookService.processGitHubWebhook(UUID.randomUUID().toString(), "workflow_run",
                "sha256=" + signature, body).processingStatus;
    }

    @Test
    void dispatchIdentitySurvivesAccessAndProviderErrorsAndThenSynchronizes() {
        var admin = createAdmin();
        var pipeline = githubPipeline(admin);
        when(gitHubApiClient.dispatchWorkflow(anyString(), anyString(), anyString(), anyString(), anyString(),
                anyString(), any())).thenReturn(Map.of("workflow_run_id", 9000000000L));
        var attempt = buildService.triggerBuild(admin, pipeline.id, null, Map.of());
        assertEquals(9000000000L, attempt.githubRunId());
        assertEquals("https://github.com/lingarobotics/learning-insights-lgc/actions/runs/9000000000",
                attempt.providerExecutionUrl());
        assertNull(attempt.githubRunAttempt());
        var cancelled = new java.util.HashMap<>(run(pipeline, attempt.githubRunId(), attempt.correlationUuid()));
        cancelled.put("display_title", "Static CI");
        cancelled.put("conclusion", "cancelled");
        when(gitHubApiClient.getWorkflowRun(anyString(), anyString(), anyString(), anyString(), eq(attempt.githubRunId())))
                .thenThrow(new org.springframework.web.client.HttpClientErrorException(HttpStatus.UNAUTHORIZED))
                .thenThrow(new org.springframework.web.client.HttpServerErrorException(HttpStatus.BAD_GATEWAY))
                .thenThrow(new org.springframework.web.client.HttpClientErrorException(HttpStatus.NOT_FOUND))
                .thenReturn(null).thenReturn(cancelled);
        for (var expected : List.of(HttpStatus.BAD_GATEWAY, HttpStatus.BAD_GATEWAY, HttpStatus.CONFLICT, HttpStatus.CONFLICT)) {
            var ex = assertThrows(ResponseStatusException.class, () -> buildService.reconcileAttempt(admin, attempt.id()));
            assertEquals(expected, ex.getStatusCode());
            assertNull(attemptRepo.findById(attempt.id()).orElseThrow().lastReconciledAt);
        }
        var result = buildService.reconcileAttempt(admin, attempt.id());
        assertEquals(BuildStatus.CANCELLED, result.status());
        assertEquals(1, result.githubRunAttempt());
        assertEquals(BuildStatus.CANCELLED, attemptRepo.findById(attempt.id()).orElseThrow().status);
        verify(gitHubApiClient, times(1)).dispatchWorkflow(anyString(), anyString(), anyString(), anyString(),
                anyString(), anyString(), any());
    }

    @Test
    void rerunRejectsUnresolvedAttemptWithoutCreatingOrDispatchingAnotherAttempt() {
        UserAccount admin = createAdmin();
        Project project = new Project();
        project.name = "Rerun guard project " + UUID.randomUUID().toString().substring(0, 6);
        project.status = "ACTIVE";
        project.owner = admin;
        project = projects.save(project);

        ProviderConnection conn = connectionService.register(
                admin, "gh-rerun-" + UUID.randomUUID().toString().substring(0, 6),
                ProviderType.GITHUB_APP, "https://api.github.com", "GITHUB_APP",
                "12345", "-----BEGIN PRIVATE KEY-----\nTEST\n-----END PRIVATE KEY-----", "sec", false);
        GitHubAppInstallation inst = new GitHubAppInstallation();
        inst.connection = conn;
        inst.installationId = Math.abs(UUID.randomUUID().getMostSignificantBits()) % 100000000L + 1L;
        inst.accountLogin = "lingarobotics";
        inst.stateToken = UUID.randomUUID().toString();
        inst.lifecycleStatus = GitHubInstallationStatus.ACTIVE;
        inst.initiatedBy = admin;
        inst = installationRepo.save(inst);

        RepositoryIntegration repo = new RepositoryIntegration();
        repo.project = project;
        repo.providerType = com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryProviderType.GITHUB;
        repo.githubInstallation = inst;
        repo.externalRepoId = "rerun-" + UUID.randomUUID().toString().substring(0, 6);
        repo.ownerName = "lingarobotics";
        repo.repoName = "learning-insights-lgc";
        repo.fullName = "lingarobotics/learning-insights-lgc";
        repo.htmlUrl = "https://github.com/lingarobotics/learning-insights-lgc";
        repo.defaultBranch = "main";
        repo.registeredBy = admin;
        repo.responsibleEmployee = admin;
        repo.pmOwner = admin;
        repo = repoIntegrationRepo.save(repo);

        PipelineConfiguration pipeline = new PipelineConfiguration();
        pipeline.project = project;
        pipeline.repositoryIntegration = repo;
        pipeline.name = "Rerun guard pipeline";
        pipeline.executionProvider = ExecutionProvider.GITHUB_ACTIONS;
        pipeline.workflowOrJobIdentifier = ".github/workflows/ci.yml";
        pipeline.branch = "main";
        pipeline.approvalStatus = PipelineApprovalStatus.APPROVED;
        pipeline.enabled = true;
        pipeline.configuredBy = admin;
        pipeline = pipelineRepo.save(pipeline);

        CicdBuild build = new CicdBuild();
        build.project = project;
        build.pipeline = pipeline;
        build.buildNumber = 1;
        build.branch = "main";
        build.status = BuildStatus.QUEUED;
        build.triggeredBy = admin;
        build = buildRepo.save(build);

        CicdBuildAttempt activeAttempt = new CicdBuildAttempt();
        activeAttempt.build = build;
        activeAttempt.pipeline = pipeline;
        activeAttempt.attemptNumber = 1;
        activeAttempt.correlationUuid = "rerun-guard-" + UUID.randomUUID();
        activeAttempt.executionProvider = ExecutionProvider.GITHUB_ACTIONS;
        activeAttempt.dispatchStatus = DispatchStatus.DISPATCHED;
        activeAttempt.status = BuildStatus.QUEUED;
        activeAttempt.triggeredBy = admin;
        attemptRepo.save(activeAttempt);
        Long rerunBuildId = build.id;

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> buildService.rerunBuild(admin, rerunBuildId));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals(1, attemptRepo.findAllByBuildIdOrderByAttemptNumberDesc(rerunBuildId).size());
    }

    @Test
    void githubAppHealthCheckRejectsInvalidKeyWithoutExposingSecret() {
        UserAccount admin = createAdmin();
        String badKey = "NOT-A-VALID-PEM-KEY-SECRET";
        ProviderConnection conn = connectionService.register(
                admin, "gh-bad-" + UUID.randomUUID().toString().substring(0, 6),
                ProviderType.GITHUB_APP, "https://api.github.com", "GITHUB_APP",
                "12345", badKey, null, false);

        when(gitHubApiClient.createAppJwt(eq("12345"), eq(badKey)))
                .thenThrow(new IllegalStateException("Failed to sign GitHub App JWT"));

        ProviderConnection checked = connectionService.checkHealth(admin, conn.id);
        assertEquals(HealthStatus.UNHEALTHY, checked.lastHealthStatus);
        assertTrue(checked.lastHealthMessage.contains("Invalid GitHub App private key format"));
        assertFalse(checked.lastHealthMessage.contains(badKey));
    }

    private UserAccount createAdmin() {
        UserAccount u = new UserAccount();
        u.userId = "ADM-P0-" + UUID.randomUUID().toString().substring(0, 6);
        u.email = u.userId.toLowerCase() + "@neuroforge.test";
        u.name = "Admin";
        u.role = AppRole.ADMIN;
        u.employmentStatus = EmploymentStatus.ACTIVE;
        u.credentialStatus = CredentialStatus.ACTIVE;
        u.keycloakSubject = "sub-" + u.userId;
        return users.save(u);
    }
}
