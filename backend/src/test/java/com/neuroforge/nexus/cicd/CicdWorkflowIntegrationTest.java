package com.neuroforge.nexus.cicd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.neuroforge.nexus.cicd.domain.CicdBuild;
import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdDeployment;
import com.neuroforge.nexus.cicd.domain.CicdEnums.AnalysisLifecycleStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DeploymentStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DiscoveryMode;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DispatchStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.EnvironmentName;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import com.neuroforge.nexus.cicd.domain.CicdEnums.GitHubInstallationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.HealthStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.PipelineApprovalStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGatePolicy;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGateStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RollbackStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnvironment;
import com.neuroforge.nexus.cicd.domain.CicdRelease;
import com.neuroforge.nexus.cicd.domain.CicdRollback;
import com.neuroforge.nexus.cicd.domain.ContainerImage;
import com.neuroforge.nexus.cicd.domain.ContainerImageRepository;
import com.neuroforge.nexus.cicd.domain.GitHubAppInstallation;
import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.domain.SonarQubeAnalysis;
import com.neuroforge.nexus.cicd.domain.SonarQubeProjectAssociation;
import com.neuroforge.nexus.cicd.integration.docker.ContainerArtifactService;
import com.neuroforge.nexus.cicd.integration.github.GitHubIntegrationService;
import com.neuroforge.nexus.cicd.integration.sonarqube.SonarQubeService;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import com.neuroforge.nexus.cicd.repository.CicdBuildRepository;
import com.neuroforge.nexus.cicd.repository.SonarQubeAnalysisRepository;
import com.neuroforge.nexus.cicd.service.BuildExecutionService;
import com.neuroforge.nexus.cicd.service.CicdDashboardService;
import com.neuroforge.nexus.cicd.service.DeploymentAndReleaseService;
import com.neuroforge.nexus.cicd.service.PipelineService;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.neuroforge.nexus.cicd.service.WebhookProcessingService;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.ProjectMembership;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.ProjectMembershipRepository;
import com.neuroforge.nexus.repository.ProjectRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:m3cicd;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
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
class CicdWorkflowIntegrationTest {

    @Autowired private UserRepository users;
    @Autowired private ProjectRepository projects;
    @Autowired private ProjectMembershipRepository memberships;
    @Autowired private ProviderConnectionService connectionService;
    @Autowired private GitHubIntegrationService gitHubService;
    @Autowired private PipelineService pipelineService;
    @Autowired private BuildExecutionService buildService;
    @Autowired private CicdBuildRepository buildRepo;
    @Autowired private CicdBuildAttemptRepository attemptRepo;
    @Autowired private SonarQubeService sonarService;
    @Autowired private SonarQubeAnalysisRepository sonarAnalysisRepo;
    @Autowired private ContainerArtifactService containerService;
    @Autowired private com.neuroforge.nexus.cicd.repository.ContainerImageRepositoryJpa images;
    @Autowired private com.neuroforge.nexus.cicd.repository.CicdPublicationRepository publications;
    @Autowired private DeploymentAndReleaseService deploymentService;
    @Autowired private WebhookProcessingService webhookService;
    @Autowired private CicdDashboardService dashboardService;

    private UserAccount admin;
    private UserAccount pm;
    private UserAccount devops;
    private Project project;

    @BeforeEach
    void setUp() {
        admin = createUser("ADM-1", AppRole.ADMIN);
        pm = createUser("PM-1", AppRole.PROJECT_MANAGER);
        devops = createUser("DEVOPS-1", AppRole.DEVOPS_ENGINEER);

        project = new Project();
        project.name = "NeuroForge M3 Project";
        project.description = "CI/CD test project";
        project.status = "ACTIVE";
        project.owner = pm;
        project = projects.save(project);

        addMembership(project, pm);
        addMembership(project, devops);
    }

    @Test
    void jenkinsPipelineRequiresAnActiveConnectionIdButNotAHealthyProbe() {
        ProviderConnection ghConn = connectionService.register(admin, "github-for-jenkins", ProviderType.GITHUB_APP,
                "https://api.github.com", "GITHUB_APP_JWT", "12345", null, null, true);
        ghConn = connectionService.approve(admin, ghConn.id, true);
        var installation = gitHubService.initiateInstallation(devops, ghConn.id).installation();
        var activeInstallation = gitHubService.approveInstallation(admin,
                gitHubService.handleCallback(devops, installation.stateToken, 999002L, "install").id);
        RepositoryIntegration repo = gitHubService.registerRepository(pm, project.id, activeInstallation.id,
                "repo-jenkins", "neuroforge", "nexus", "https://github.com/neuroforge/nexus", "main",
                pm.userId, admin.userId, List.of(devops.userId));

        ProviderConnection jenkins = connectionService.register(admin, "jenkins-for-pipeline", ProviderType.JENKINS,
                "http://127.0.0.1", "BASIC_API_TOKEN", "ci-user", "api-token", null, true);
        ResponseStatusException missing = assertThrows(ResponseStatusException.class, () ->
                pipelineService.create(devops, project.id, repo.id, "Jenkins CI", ExecutionProvider.JENKINS,
                        null, "ci-job", DiscoveryMode.AUTOMATIC, "main", null,
                        null, null, null, null, null));
        assertEquals(HttpStatus.BAD_REQUEST, missing.getStatusCode());

        Long jenkinsId = jenkins.id;
        ResponseStatusException pending = assertThrows(ResponseStatusException.class, () ->
                pipelineService.create(devops, project.id, repo.id, "Jenkins CI", ExecutionProvider.JENKINS,
                        jenkinsId, "ci-job", DiscoveryMode.AUTOMATIC, "main", null,
                        null, null, null, null, null));
        assertEquals(HttpStatus.CONFLICT, pending.getStatusCode());

        jenkins = connectionService.approve(admin, jenkinsId, true);
        jenkins.lastHealthStatus = HealthStatus.UNHEALTHY;
        PipelineConfiguration pipeline = pipelineService.create(devops, project.id, repo.id, "Jenkins CI",
                ExecutionProvider.JENKINS, jenkinsId, "ci-job", DiscoveryMode.AUTOMATIC, "main",
                null, null, null, null, null, null);
        assertEquals(jenkinsId, pipeline.providerConnection.id);
        assertEquals(project.id, pipeline.project.id);
    }

    @Test
    void enforcesOwnershipAndPermissionsAcrossEndToEndM3Lifecycle() throws Exception {
        // 1. Register GitHub App & Jenkins & SonarQube & Docker Registry connections (Admin only)
        assertThrows(ResponseStatusException.class, () ->
                connectionService.register(pm, "gh-conn", ProviderType.GITHUB_APP,
                        "https://api.github.com", "GITHUB_APP_JWT", "12345", "pk", "whsec_gh", false));

        ProviderConnection ghConn = connectionService.register(admin, "gh-conn", ProviderType.GITHUB_APP,
                "https://api.github.com", "GITHUB_APP_JWT", "12345", null, "whsec_gh", true);
        ghConn = connectionService.approve(admin, ghConn.id, true);
        ProviderConnection sonarConn = connectionService.register(admin, "sonar-conn", ProviderType.SONARQUBE,
                "https://sonar.example.com", "BEARER_TOKEN", null, "sonar_tok", "whsec_sonar", true);
        sonarConn = connectionService.approve(admin, sonarConn.id, true);
        ProviderConnection dockerConn = connectionService.register(admin, "docker-conn", ProviderType.DOCKER_REGISTRY,
                "https://registry-1.docker.io", "REGISTRY_BASIC", "nfbot", "docker_tok", null, true);
        dockerConn = connectionService.approve(admin, dockerConn.id, true);

        // 2. GitHub App installation lifecycle (DevOps can initiate; Admin approves)
        var init = gitHubService.initiateInstallation(devops, ghConn.id);
        GitHubAppInstallation inst = gitHubService.handleCallback(devops, init.installation().stateToken, 999001L, "install");
        assertEquals(GitHubInstallationStatus.PENDING_APPROVAL, inst.lifecycleStatus);
        assertThrows(ResponseStatusException.class, () -> gitHubService.approveInstallation(pm, inst.id));
        GitHubAppInstallation activeInst = gitHubService.approveInstallation(admin, inst.id);
        assertEquals(GitHubInstallationStatus.ACTIVE, activeInst.lifecycleStatus);

        // 3. Repository registration: DevOps FORBIDDEN; PM & Admin ALLOWED
        assertThrows(ResponseStatusException.class, () ->
                gitHubService.registerRepository(devops, project.id, activeInst.id,
                        "repo-101", "neuroforge", "nexus", "https://github.com/neuroforge/nexus", "main",
                        pm.userId, admin.userId, List.of(devops.userId)));

        RepositoryIntegration repo = gitHubService.registerRepository(pm, project.id, activeInst.id,
                "repo-101", "neuroforge", "nexus", "https://github.com/neuroforge/nexus", "main",
                pm.userId, admin.userId, List.of(devops.userId));
        assertEquals("neuroforge/nexus", repo.fullName);

        // 4. SonarQube & Container Image Repository associations
        SonarQubeProjectAssociation sonarAssoc = sonarService.associateProject(
                devops, sonarConn.id, project.id, repo.id, "nf-nexus", "NeuroForge Nexus", DiscoveryMode.MANUAL_VERIFIED);
        ContainerImageRepository imageRepo = containerService.associateRepository(
                devops, dockerConn.id, project.id, repo.id, "neuroforge/nexus-backend", DiscoveryMode.MANUAL_VERIFIED);

        // 5. Pipeline configuration (DevOps configures, Admin approves)
        PipelineConfiguration pipeline = pipelineService.create(
                devops, project.id, repo.id, "Main CI/CD", ExecutionProvider.GITHUB_ACTIONS, ghConn.id,
                ".github/workflows/ci-cd.yml", DiscoveryMode.AUTOMATIC, "main", null,
                null, null, QualityGatePolicy.BLOCK_ON_FAIL, sonarAssoc.id, imageRepo.id);
        assertEquals(PipelineApprovalStatus.PENDING_APPROVAL, pipeline.approvalStatus);
        assertFalse(pipeline.enabled);

        final Long pipelineId = pipeline.id;
        assertThrows(ResponseStatusException.class, () -> pipelineService.approve(pm, pipelineId, true));
        pipeline = pipelineService.approve(admin, pipelineId, true);
        assertTrue(pipeline.enabled);

        // 6. Build & BuildAttempt + OUTCOME_UNKNOWN recovery (PM forbidden from recovery!)
        CicdBuild build = new CicdBuild();
        build.project = project;
        build.pipeline = pipeline;
        build.buildNumber = 1;
        build.branch = "main";
        build.status = BuildStatus.OUTCOME_UNKNOWN;
        build.triggeredBy = devops;
        build = buildRepo.save(build);

        CicdBuildAttempt attempt = new CicdBuildAttempt();
        attempt.build = build;
        attempt.pipeline = pipeline;
        attempt.attemptNumber = 1;
        attempt.correlationUuid = UUID.randomUUID().toString();
        attempt.executionProvider = ExecutionProvider.GITHUB_ACTIONS;
        attempt.dispatchStatus = DispatchStatus.DISPATCH_UNCERTAIN;
        attempt.status = BuildStatus.OUTCOME_UNKNOWN;
        attempt.triggeredBy = devops;
        attempt = attemptRepo.save(attempt);
        build.latestAttemptId = attempt.id;
        buildRepo.save(build);

        Long attemptId = attempt.id;
        assertThrows(ResponseStatusException.class, () ->
                buildService.recoverAttempt(pm, attemptId, BuildStatus.SUCCEEDED, "PM cannot recover"));
        var recovered = buildService.recoverAttempt(devops, attemptId, BuildStatus.SUCCEEDED, "Verified run succeeded");
        assertEquals(devops.userId, recovered.recoveredByUserId());
        assertEquals(BuildStatus.SUCCEEDED, recovered.status());
        attempt = attemptRepo.findById(attemptId).orElseThrow();
        assertEquals(BuildStatus.SUCCEEDED, attempt.status);

        // 7. Webhook deduplication & invalid signature rejection
        String ghPayload = "{\"workflow_run\":{\"id\":777,\"status\":\"completed\",\"conclusion\":\"success\"},\"repository\":{\"id\":\"repo-101\"}}";
        assertThrows(ResponseStatusException.class, () ->
                webhookService.processGitHubWebhook("deliv-1", "workflow_run", "sha256=bad", ghPayload));

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("whsec_gh".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = "sha256=" + java.util.HexFormat.of().formatHex(mac.doFinal(ghPayload.getBytes(StandardCharsets.UTF_8)));
        var ev1 = webhookService.processGitHubWebhook("deliv-1", "workflow_run", sig, ghPayload);
        var ev2 = webhookService.processGitHubWebhook("deliv-1", "workflow_run", sig, ghPayload);
        assertEquals(ev1.id, ev2.id);

        // 8. SonarQube Quality Gate blocking & passing
        SonarQubeAnalysis sonar = new SonarQubeAnalysis();
        sonar.association = sonarAssoc;
        sonar.buildAttempt = attempt;
        sonar.evidenceServerId = sonarConn.id;
        sonar.analysisId = "fixture-analysis";
        sonar.ceTaskId = "fixture-task";
        sonar.lifecycleStatus = AnalysisLifecycleStatus.COMPLETED;
        sonar.qualityGateStatus = QualityGateStatus.FAILED;
        sonar = sonarAnalysisRepo.save(sonar);

        List<CicdEnvironment> envs = deploymentService.ensureAndListEnvironments(admin, project.id);
        CicdEnvironment prodEnv = envs.stream().filter(e -> e.name == EnvironmentName.PRODUCTION).findFirst().orElseThrow();

        String digest = "sha256:" + "1".repeat(64);
        Long imageRepoId = imageRepo.id;
        assertThrows(ResponseStatusException.class, () -> containerService.recordPublishedImage(
                devops, imageRepoId, attemptId, digest, "v1.0.0", null, null, null, null, null, false));
        ContainerImage fixture = new ContainerImage();
        fixture.imageRepository = imageRepo;
        fixture.project = project;
        fixture.pipeline = pipeline;
        fixture.buildAttempt = attempt;
        fixture.digest = digest;
        fixture.digestVerified = true;
        fixture.manifestVerifiedAt = java.time.LocalDateTime.now();
        ContainerImage img1 = images.save(fixture);
        var publication = new com.neuroforge.nexus.cicd.domain.CicdPublication();
        publication.attemptId = attemptId;
        publication.repositoryId = imageRepo.id;
        publication.imageId = img1.id;
        publication.digest = digest;
        publication.state = "VERIFIED";
        publication.reportedAt = publication.verifiedAt = fixture.manifestVerifiedAt;
        publications.save(publication);

        // Quality Gate FAILED blocks deployment
        assertThrows(ResponseStatusException.class, () ->
                deploymentService.initiateDeployment(devops, prodEnv.id, attemptId, img1.id, "v1.0.0"));

        sonar.qualityGateStatus = QualityGateStatus.PASSED;
        sonarAnalysisRepo.save(sonar);

        // The manifest alone cannot authorize deployment, even after the gate passes.
        publication.state = "UNAVAILABLE";
        publications.save(publication);
        assertThrows(ResponseStatusException.class, () ->
                deploymentService.initiateDeployment(devops, prodEnv.id, attemptId, img1.id, "v1.0.0"));
        publication.state = "VERIFIED";
        publications.save(publication);
        assertThrows(ResponseStatusException.class, () ->
                deploymentService.initiateDeployment(devops, prodEnv.id, attemptId, null, "v1.0.0"));

        // 9. Production deployment & two-layer approval (DevOps forbidden, no self-approval)
        CicdDeployment dep1 = deploymentService.initiateDeployment(devops, prodEnv.id, attemptId, img1.id, "v1.0.0");
        assertEquals(DeploymentStatus.PENDING_APPROVAL, dep1.status);

        assertThrows(ResponseStatusException.class, () ->
                deploymentService.decideApproval(devops, dep1.id, true, true, "DevOps cannot approve prod"));
        assertThrows(ResponseStatusException.class, () ->
                deploymentService.decideApproval(pm, dep1.id, true, false, "Missing provider protection"));

        deploymentService.decideApproval(pm, dep1.id, true, true, "Approved for production");
        var verified1 = deploymentService.verifyAndRecordOutcome(
                devops, dep1.id, true, img1.digest, "gh-dep-1", "https://github.com/run/1", null, "Release 1.0.0");
        assertEquals(DeploymentStatus.SUCCEEDED, verified1.deployment().status);
        CicdRelease release1 = verified1.release();
        assertNotNull(release1);

        // 10. Failed deployment & verified Rollback
        CicdDeployment dep2 = deploymentService.initiateDeployment(devops, prodEnv.id, attemptId, img1.id, "v1.0.1");
        deploymentService.decideApproval(admin, dep2.id, true, true, "Approved v1.0.1");
        var mismatch = deploymentService.verifyAndRecordOutcome(
                devops, dep2.id, true, "sha256:wrongdigest000000000000000000", "gh-dep-2", null, null, null);
        assertEquals(DeploymentStatus.UNVERIFIED, mismatch.deployment().status);

        CicdRollback rollback = deploymentService.initiateRollback(devops, dep2.id, release1.id, "Digest mismatch");
        rollback = deploymentService.verifyRollback(devops, rollback.id, true, img1.digest, "gh-rb-1", null);
        assertEquals(RollbackStatus.SUCCEEDED, rollback.status);
        assertTrue(rollback.digestVerified);

        // 11. Dashboard metrics reflect persisted records
        var dash = dashboardService.getProjectDashboard(admin, project.id);
        assertEquals(1, dash.totalPipelines());
        assertEquals(1, dash.totalBuilds());
        assertEquals(1, dash.successfulBuilds());
        assertEquals(1L, dash.qualityGateSummary().get("PASSED"));
        assertEquals(1, dash.containerImagesCount());
        assertEquals(2, dash.deploymentsCount());
        assertEquals(2L, dash.environmentDeploymentCounts().get("PRODUCTION"));
        assertEquals(1, dash.releasesCount());
        assertEquals(1, dash.rollbacksCount());
    }

    private UserAccount createUser(String userId, AppRole role) {
        UserAccount u = new UserAccount();
        u.userId = userId;
        u.keycloakSubject = "kc-" + userId;
        u.name = userId;
        u.email = userId.toLowerCase() + "@neuroforge.local";
        u.role = role;
        u.employmentStatus = EmploymentStatus.ACTIVE;
        u.credentialStatus = CredentialStatus.ACTIVE;
        return users.save(u);
    }

    private void addMembership(Project project, UserAccount user) {
        ProjectMembership m = new ProjectMembership();
        m.project = project;
        m.user = user;
        memberships.save(m);
    }
}
