package com.neuroforge.nexus.cicd.service;

import static com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider.GITHUB_ACTIONS;
import static com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider.JENKINS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.cicd.api.CicdModels.PipelineDto;
import com.neuroforge.nexus.cicd.api.CodeAnalysisController.CodeAnalysisRunDto;
import com.neuroforge.nexus.cicd.domain.CicdBuild;
import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DispatchStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import com.neuroforge.nexus.cicd.domain.CicdEnums.GitHubInstallationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryProviderType;
import com.neuroforge.nexus.cicd.domain.ContainerImageRepository;
import com.neuroforge.nexus.cicd.domain.GitHubAppInstallation;
import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.domain.SonarQubeProjectAssociation;
import com.neuroforge.nexus.cicd.integration.github.GitHubApiClient;
import com.neuroforge.nexus.cicd.integration.github.GitHubIntegrationService;
import com.neuroforge.nexus.cicd.integration.jenkins.JenkinsApiClient;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import com.neuroforge.nexus.cicd.repository.CicdBuildRepository;
import com.neuroforge.nexus.cicd.repository.CodeAnalysisRunRepository;
import com.neuroforge.nexus.cicd.repository.PipelineConfigurationRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.cicd.domain.CicdEnums.*;
import com.neuroforge.nexus.cicd.domain.CodeAnalysisRun;
import com.neuroforge.nexus.cicd.integration.docker.ContainerRegistryClient;
import com.neuroforge.nexus.cicd.integration.sonarqube.SonarQubeApiClient;
import com.neuroforge.nexus.cicd.integration.sonarqube.SonarQubeService;
import com.neuroforge.nexus.cicd.repository.CicdPublicationRepository;
import com.neuroforge.nexus.cicd.repository.SonarQubeAnalysisRepository;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.Hibernate;
import org.hibernate.SessionFactory;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@DataJpaTest(showSql = false, properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.open-in-view=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                + "com.neuroforge.nexus.cicd.service.CicdFetchPlanTest$SqlCapture"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({EvidenceReconciler.class, SonarQubeService.class, BuildExecutionService.class, CicdAccessService.class, CicdDashboardService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class CicdFetchPlanTest {
    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        boolean postgres = Boolean.getBoolean("m3.postgres");
        registry.add("spring.datasource.url", () -> postgres
                ? "jdbc:tc:postgresql:16-alpine:///m3fetch" : "jdbc:h2:mem:m3fetch;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        registry.add("spring.datasource.driver-class-name", () -> postgres
                ? "org.testcontainers.jdbc.ContainerDatabaseDriver" : "org.h2.Driver");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
    }

    public static class SqlCapture implements StatementInspector {
        final List<String> selects = java.util.Collections.synchronizedList(new ArrayList<>());
        boolean oversizeNextAttemptQuery;

        @Override
        public String inspect(String sql) {
            if (sql.startsWith("select ")) {
                selects.add(sql);
                if (oversizeNextAttemptQuery && sql.contains(" from cicd_build_attempts ")) {
                    oversizeNextAttemptQuery = false;
                    // Reproduce PostgreSQL 54011 on the isolated database without changing the model.
                    return "select " + "1,".repeat(1664) + sql.substring("select ".length());
                }
            }
            return sql;
        }
    }

    @Autowired private EntityManager em;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private CicdBuildAttemptRepository attempts;
    @Autowired private CicdBuildRepository builds;
    @Autowired private PipelineConfigurationRepository pipelines;
    @Autowired private BuildExecutionService service;
    @Autowired private CicdDashboardService dashboard;
    @MockitoBean private GitHubIntegrationService installations;
    @MockitoBean private GitHubApiClient github;
    @MockitoBean private JenkinsApiClient jenkins;
    @MockitoBean private PipelineService pipelineService;
    @MockitoBean private CicdAuditService audit;

    @Autowired private EvidenceReconciler evidence;
    @Autowired private CodeAnalysisRunRepository runs;
    @Autowired private CicdPublicationRepository publications;
    @Autowired private SonarQubeAnalysisRepository analyses;
    @MockitoBean private ContainerRegistryClient registry;
    @MockitoBean private ProviderConnectionService providers;
    @MockitoBean private SonarQubeApiClient sonar;
    @MockitoBean private ExecutionEvidence archives;

    private SqlCapture capture;
    private List<String> selects;
    private UserAccount owner;
    private Project project;
    private PipelineConfiguration pipeline;
    private int buildNumber;

    @BeforeEach
    void setUp() {
        var factory = em.getEntityManagerFactory().unwrap(SessionFactory.class);
        capture = (SqlCapture) factory.getSessionFactoryOptions().getStatementInspector();
        selects = capture.selects;
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            owner = new UserAccount();
            owner.userId = UUID.randomUUID().toString();
            owner.keycloakSubject = owner.userId;
            owner.name = "Owner";
            owner.email = owner.userId + "@example.test";
            owner.role = AppRole.PROJECT_MANAGER;
            owner.employmentStatus = EmploymentStatus.ACTIVE;
            em.persist(owner);
            project = new Project();
            project.owner = owner;
            project.name = "Fetch " + owner.userId;
            em.persist(project);
        });
        selects.clear();
    }

    private ProviderConnection connection(ProviderType type) {
        var connection = new ProviderConnection();
        connection.name = type + "-" + UUID.randomUUID();
        connection.providerType = type;
        connection.baseUrl = "https://example.test";
        connection.authType = "test";
        connection.createdBy = owner;
        em.persist(connection);
        return connection;
    }

    private PipelineConfiguration pipeline(ExecutionProvider provider) {
        var installation = new GitHubAppInstallation();
        installation.connection = connection(ProviderType.GITHUB_APP);
        installation.installationId = project.id;
        installation.stateToken = UUID.randomUUID().toString();
        installation.lifecycleStatus = GitHubInstallationStatus.ACTIVE;
        installation.initiatedBy = owner;
        em.persist(installation);

        var repo = new RepositoryIntegration();
        repo.project = project;
        repo.providerType = RepositoryProviderType.GITHUB;
        repo.githubInstallation = installation;
        repo.externalRepoId = UUID.randomUUID().toString();
        repo.ownerName = "owner";
        repo.repoName = "app";
        repo.fullName = "owner/app";
        repo.htmlUrl = "https://example.test/" + repo.fullName;
        repo.registeredBy = repo.responsibleEmployee = repo.pmOwner = owner;
        em.persist(repo);

        var sonar = new SonarQubeProjectAssociation();
        sonar.connection = connection(ProviderType.SONARQUBE);
        sonar.repositoryIntegration = repo;
        sonar.project = project;
        sonar.sonarProjectKey = sonar.sonarProjectName = repo.externalRepoId;
        sonar.associatedBy = owner;
        em.persist(sonar);
        var image = new ContainerImageRepository();
        image.registryConnection = connection(ProviderType.DOCKER_REGISTRY);
        image.repositoryIntegration = repo;
        image.project = project;
        image.imageRepository = repo.fullName;
        image.associatedBy = owner;
        em.persist(image);

        var config = new PipelineConfiguration();
        config.project = project;
        config.repositoryIntegration = repo;
        config.providerConnection = provider == JENKINS ? connection(ProviderType.JENKINS) : installation.connection;
        config.name = "Pipeline";
        config.executionProvider = provider;
        config.workflowOrJobIdentifier = provider == JENKINS ? "folder/app" : ".github/workflows/ci.yml";
        config.branch = "main";
        config.configuredBy = owner;
        config.enabled = true;
        config.sonarqubeAssociation = sonar;
        config.imageRepository = image;
        em.persist(config);
        return config;
    }

    private CicdBuildAttempt build(BuildStatus status, Long duration) {
        var build = new CicdBuild();
        build.project = project;
        build.pipeline = pipeline;
        build.buildNumber = ++buildNumber;
        build.branch = "main";
        build.status = status;
        build.triggeredBy = owner;
        em.persist(build);
        var attempt = new CicdBuildAttempt();
        attempt.build = build;
        attempt.pipeline = pipeline;
        attempt.attemptNumber = 1;
        attempt.correlationUuid = UUID.randomUUID().toString();
        attempt.executionProvider = pipeline.executionProvider;
        attempt.dispatchStatus = DispatchStatus.DISPATCHED;
        attempt.status = status;
        attempt.durationSeconds = duration;
        attempt.triggeredBy = owner;
        if (pipeline.executionProvider == JENKINS) {
            attempt.jenkinsQueueId = 42L;
        }
        em.persist(attempt);
        build.latestAttemptId = attempt.id;
        return attempt;
    }

    private PipelineConfiguration approvedPipeline() {
        var p = pipeline(JENKINS);
        p.approvalStatus = PipelineApprovalStatus.APPROVED;
        p.providerConnection.status = p.repositoryIntegration.githubInstallation.connection.status =
                p.sonarqubeAssociation.connection.status = p.imageRepository.registryConnection.status = ConnectionStatus.ACTIVE;
        return p;
    }

    private Long successfulStandaloneBuild() {
        var tx = new TransactionTemplate(transactions);
        String sha = "a".repeat(40);
        when(installations.getInstallationToken(any())).thenReturn("fixture");
        when(github.branchRevision(any(), any(), any(), any(), any())).thenReturn(sha);
        when(jenkins.triggerJob(any(), any(), any())).thenReturn(77L);
        Long id = tx.execute(x -> {
            pipeline = approvedPipeline();
            pipeline.imageRepository = null;
            pipeline.workflowOrJobIdentifier = "NeuroForge-Code-Analysis";
            var dto = service.prepareAnalysis(owner, pipeline);
            var run = new CodeAnalysisRun();
            run.executionAttemptId = dto.id();
            run.project = project;
            run.association = pipeline.sonarqubeAssociation;
            run.repositoryIntegration = pipeline.repositoryIntegration;
            run.branch = pipeline.branch;
            run.initiatedBy = owner;
            em.persist(run);
            return dto.id();
        });
        service.dispatchAnalysis(id);
        tx.executeWithoutResult(x -> {
            var a = em.find(CicdBuildAttempt.class, id);
            assertThat(a.jenkinsQueueId).isEqualTo(77L);
            assertThat(a.build.commitSha).isEqualTo(sha);
            a.jenkinsBuildNumber = 6;
            a.status = BuildStatus.SUCCEEDED;
        });
        return id;
    }

    @Test
    void firstPollAfterExpiryTimesOutBeforeFetchingTheArchive() {
        Long id = successfulStandaloneBuild();
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(x ->
                em.find(CicdBuildAttempt.class, id).evidenceUntil = java.time.LocalDateTime.now().minusHours(9));
        assertThat(attempts.pendingEvidence()).contains(id);
        tx.executeWithoutResult(x -> evidence.process(id, true));
        assertThat(attempts.pendingEvidence()).doesNotContain(id);
        var run = runs.findByExecutionAttemptId(id).orElseThrow();
        assertThat(run.status).isEqualTo(CodeAnalysisRun.RunStatus.TIMED_OUT);
        assertThat(run.failureCategory).isEqualTo("EVIDENCE_TIMEOUT");
        verifyNoInteractions(archives, sonar);
    }

    @Test
    void missingStandaloneArchiveClosesRunAfterTransientFailure() {
        var tx = new TransactionTemplate(transactions);
        Long id = successfulStandaloneBuild();
        when(archives.retrieve(any(), eq("sonar")))
                .thenThrow(new JenkinsApiClient.ArtifactHttpException(503))
                .thenThrow(new JenkinsApiClient.ArtifactHttpException(404));
        tx.executeWithoutResult(x -> evidence.process(id, true));
        assertThat(attempts.pendingEvidence()).contains(id);
        tx.executeWithoutResult(x -> evidence.process(id, true));
        assertThat(attempts.pendingEvidence()).doesNotContain(id);
        var run = runs.findByExecutionAttemptId(id).orElseThrow();
        assertThat(run.status).isEqualTo(CodeAnalysisRun.RunStatus.FAILED);
        assertThat(run.failureCategory).isEqualTo("JENKINS_ARTIFACT_HTTP_404");
        assertThat(run.ceTaskId).isNull();
        verifyNoInteractions(sonar);
    }

    @Test
    void submittedRunKeepsPollingTheSameTaskUntilItsGateIsAvailable() {
        var tx = new TransactionTemplate(transactions);
        Long id = successfulStandaloneBuild();
        String key = pipeline.sonarqubeAssociation.sonarProjectKey;
        when(archives.retrieve(any(), eq("sonar")))
                .thenReturn(new ObjectMapper().createObjectNode().put("task", "ce-poll"));
        when(sonar.getCeTask(any(), eq("ce-poll")))
                .thenReturn(Map.of("task", Map.of("id", "ce-poll", "componentKey", key, "status", "PENDING")))
                .thenReturn(Map.of("task", Map.of("id", "ce-poll", "componentKey", key, "status", "IN_PROGRESS")))
                .thenReturn(Map.of("task", Map.of("id", "ce-poll", "componentKey", key, "status", "SUCCESS",
                        "analysisId", "analysis-poll")));
        when(sonar.getQualityGateByAnalysisId(any(), eq("analysis-poll")))
                .thenReturn(Map.of("projectStatus", Map.of("status", "OK")));

        // Submission, PENDING and IN_PROGRESS each commit in a separate scheduler transaction.
        for (int pass = 0; pass < 3; pass++) {
            tx.executeWithoutResult(x -> evidence.process(id, true));
            var dto = CodeAnalysisRunDto.from(runs.findByExecutionAttemptId(id).orElseThrow());
            assertThat(dto.status()).isEqualTo("SUBMITTED");
            assertThat(dto.ceTaskId()).isEqualTo("ce-poll");
            assertThat(dto.analysisId()).isNull();
            assertThat(dto.failureCategory()).isNull();
            assertThat(attempts.pendingEvidence()).contains(id);
        }
        tx.executeWithoutResult(x -> evidence.process(id, true));
        var dto = CodeAnalysisRunDto.from(runs.findByExecutionAttemptId(id).orElseThrow());
        assertThat(dto.status()).isEqualTo("COMPLETED");
        assertThat(dto.analysisId()).isEqualTo("analysis-poll");
        assertThat(attempts.pendingEvidence()).doesNotContain(id);
        assertThat(analyses.findAllByCeTaskId("ce-poll")).singleElement()
                .satisfies(a -> assertThat(a.qualityGateStatus).isEqualTo(QualityGateStatus.PASSED));
        org.mockito.Mockito.verify(archives).retrieve(any(), eq("sonar"));
        org.mockito.Mockito.verify(sonar).getQualityGateByAnalysisId(any(), eq("analysis-poll"));
    }

    @ParameterizedTest
    @CsvSource({"FAILED,FAILED,CE_FAILED", "CANCELED,CANCELLED,CE_CANCELLED"})
    void unsuccessfulCeClosesTheRunWithoutChangingJenkinsSuccess(String ce, String status, String reason) {
        var tx = new TransactionTemplate(transactions);
        Long id = successfulStandaloneBuild();
        String task = "ce-" + ce;
        when(archives.retrieve(any(), eq("sonar"))).thenReturn(new ObjectMapper().createObjectNode().put("task", task));
        when(sonar.getCeTask(any(), eq(task))).thenReturn(Map.of("task", Map.of("id", task,
                "componentKey", pipeline.sonarqubeAssociation.sonarProjectKey, "status", ce)));
        tx.executeWithoutResult(x -> evidence.process(id, true));
        tx.executeWithoutResult(x -> evidence.process(id, true));
        var dto = CodeAnalysisRunDto.from(runs.findByExecutionAttemptId(id).orElseThrow());
        assertThat(dto.status()).isEqualTo(status);
        assertThat(dto.failureCategory()).isEqualTo(reason);
        assertThat(dto.failureMessage()).isEqualTo(reason.replace('_', ' '));
        assertThat(dto.analysisId()).isNull();
        assertThat(attempts.findById(id).orElseThrow().status).isEqualTo(BuildStatus.SUCCEEDED);
        assertThat(attempts.pendingEvidence()).doesNotContain(id);
    }

    @Test
    void independentDispatchAndFailedGateKeepTheExactStandaloneOrigin() {
        var tx = new TransactionTemplate(transactions);
        Long id = successfulStandaloneBuild();
        var task = new ObjectMapper().createObjectNode().put("task", "ce42");
        when(archives.retrieve(any(), eq("sonar"))).thenReturn(task);
        when(sonar.getCeTask(any(), eq("ce42"))).thenReturn(Map.of("task", Map.of(
                "id", "ce42", "componentKey", pipeline.sonarqubeAssociation.sonarProjectKey,
                "status", "SUCCESS", "analysisId", "analysis42")));
        when(sonar.getQualityGateByAnalysisId(any(), eq("analysis42")))
                .thenReturn(Map.of("projectStatus", Map.of("status", "ERROR")));
        tx.executeWithoutResult(x -> evidence.process(id, true));
        assertThat(attempts.pendingEvidence()).contains(id);
        tx.executeWithoutResult(x -> evidence.process(id, true));
        assertThat(attempts.pendingEvidence()).doesNotContain(id);
        tx.executeWithoutResult(x -> evidence.process(id, true));
        tx.executeWithoutResult(x -> {
            var result = analyses.findByEvidenceServerIdAndCeTaskId(pipeline.sonarqubeAssociation.connection.id, "ce42").orElseThrow();
            assertThat(result.buildAttempt).isNull();
            assertThat(result.triggerSource).isEqualTo("STANDALONE");
            assertThat(result.codeAnalysisRun.status).isEqualTo(CodeAnalysisRun.RunStatus.COMPLETED);
            assertThat(result.codeAnalysisRun.ceTaskId).isEqualTo("ce42");
            assertThat(result.codeAnalysisRun.analysisId).isEqualTo("analysis42");
            assertThat(result.qualityGateStatus).isEqualTo(QualityGateStatus.FAILED);
        });
        org.mockito.Mockito.verify(archives).retrieve(any(), eq("sonar"));
        verifyNoInteractions(registry);
    }

    @Test
    void concurrentPublicationRetriesPreserveBothProducersAndCicdOrigin() throws Exception {
        var tx = new TransactionTemplate(transactions);
        var ids = tx.execute(x -> {
            pipeline = approvedPipeline();
            var first = build(BuildStatus.SUCCEEDED, 1L);
            var second = build(BuildStatus.SUCCEEDED, 2L);
            for (var a : List.of(first, second)) {
                a.build.commitSha = "b".repeat(40);
                a.evidenceContext = ExecutionEvidence.context(pipeline, a.build.commitSha);
                a.evidenceUntil = java.time.LocalDateTime.now().plusMinutes(10);
            }
            return List.of(first.id, second.id);
        });
        String digest = "sha256:" + "1".repeat(64);
        var mapper = new ObjectMapper();
        var oci = mapper.createObjectNode().put("digest", digest);
        var task = mapper.createObjectNode().put("task", "ce-ci");
        when(archives.retrieve(any(), eq("oci"))).thenReturn(oci);
        when(archives.retrieve(any(), eq("sonar"))).thenReturn(task);
        when(registry.fetchManifest(any(), eq("owner/app"), eq(digest)))
                .thenThrow(new IllegalStateException("unavailable"))
                .thenReturn(new ContainerRegistryClient.ManifestResult(digest, "application/vnd.oci.image.index.v1+json", 60L, Map.of()));
        tx.executeWithoutResult(x -> evidence.process(ids.getFirst(), true));
        var result = analyses.findByBuildAttemptIdAndEvidenceServerIdIsNotNull(ids.getFirst()).orElseThrow();
        assertThat(result.codeAnalysisRun).isNull();
        assertThat(result.triggerSource).isEqualTo("CICD_BUILD");
        for (var id : ids) {
            Runnable delivery = () -> tx.executeWithoutResult(x -> evidence.process(id, false));
            delivery.run();
            if (id.equals(ids.getFirst())) {
                delivery.run();
                assertThat(publications.findById(id).orElseThrow().state).isEqualTo("UNAVAILABLE");
            }
            try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
                var one = pool.submit(delivery);
                var two = pool.submit(delivery);
                one.get();
                two.get();
            }
        }
        var rows = publications.findAllById(ids);
        assertThat(rows).hasSize(2).allMatch(p -> "VERIFIED".equals(p.state));
        assertThat(rows.getFirst().imageId).isNotNull().isEqualTo(rows.getLast().imageId);
        org.mockito.Mockito.verify(archives, org.mockito.Mockito.times(2)).retrieve(any(), eq("oci"));
    }

    private CicdBuildAttempt queued(ExecutionProvider provider) {
        return new TransactionTemplate(transactions).execute(tx -> {
            pipeline = pipeline(provider);
            return build(BuildStatus.QUEUED, null);
        });
    }

    @Test
    void pollingReadsOnlyIdsAndOrdinaryLookupKeepsOptionalAssociationsLazy() {
        var attempt = queued(GITHUB_ACTIONS);
        selects.clear();
        assertThat(attempts.findIdsByStatusIn(List.of(BuildStatus.QUEUED))).contains(attempt.id);
        assertThat(selects).singleElement().asString().matches("select \\w+\\.id from cicd_build_attempts .*")
                .doesNotContain(" join ");
        selects.clear();
        var loaded = attempts.findById(attempt.id).orElseThrow();
        assertThat(loaded.build.id).isEqualTo(attempt.build.id);
        assertThat(loaded.pipeline.id).isEqualTo(pipeline.id);
        assertThat(selects).hasSize(1);
        assertBounded("ordinary", selects.getFirst(), 1000);
        assertThat(selects.getFirst()).doesNotContain("sonarqube_project_associations", "container_image_repositories");
        var detached = pipelines.findById(pipeline.id).orElseThrow();
        assertThat(Hibernate.isInitialized(detached.sonarqubeAssociation)).isFalse();
        assertThat(Hibernate.isInitialized(detached.imageRepository)).isFalse();
        var dto = PipelineDto.from(detached);
        assertThat(dto.sonarqubeAssociationId()).isEqualTo(pipeline.sonarqubeAssociation.id);
        assertThat(dto.imageRepositoryId()).isEqualTo(pipeline.imageRepository.id);
    }

    @Test
    void githubReconciliationPersistsIdentityAndReturnsDetachedDto() {
        var attempt = queued(GITHUB_ACTIONS);
        when(installations.getInstallationToken(any())).thenAnswer(call -> {
            GitHubAppInstallation installation = call.getArgument(0);
            assertThat(installation.installationId).isEqualTo(project.id);
            assertThat(installation.connection.providerType).isEqualTo(ProviderType.GITHUB_APP);
            return "stub";
        });
        var run = Map.<String, Object>of("display_title", "NeuroForge " + attempt.correlationUuid,
                "id", 303L, "run_attempt", 2, "status", "in_progress", "event", "workflow_dispatch",
                "head_branch", "main", "path", ".github/workflows/ci.yml",
                "repository", Map.of("id", pipeline.repositoryIntegration.externalRepoId));
        when(github.listWorkflowRuns(eq("https://example.test"), eq("stub"), eq("owner"), eq("app"),
                eq(".github/workflows/ci.yml"), eq("main"), any())).thenReturn(List.of(run));
        when(github.getWorkflowRun("https://example.test", "stub", "owner", "app", 303L)).thenReturn(run);
        selects.clear();
        var dto = service.reconcileAttempt(owner, attempt.id);
        assertProviderPlan(GITHUB_ACTIONS);
        assertThat(dto.id()).isEqualTo(attempt.id);
        assertThat(dto.pipelineId()).isEqualTo(pipeline.id);
        assertThat(dto.buildId()).isEqualTo(attempt.build.id);
        assertThat(dto.triggeredByUserId()).isEqualTo(owner.userId);
        assertThat(dto.recoveredByUserId()).isNull();
        assertThat(dto.githubRunId()).isEqualTo(303L);
        assertThat(dto.githubRunAttempt()).isEqualTo(2);
        assertThat(dto.providerExecutionUrl()).isEqualTo("https://github.com/owner/app/actions/runs/303");
        assertThat(dto.lastReconciledAt()).isNotNull();
        assertThat(new ObjectMapper().writeValueAsString(dto)).contains("\"githubRunId\":303", "\"buildId\":");
        assertThat(attempts.findById(attempt.id).orElseThrow().githubRunId).isEqualTo(303L);
        assertThat(builds.findById(attempt.build.id).orElseThrow().status).isEqualTo(BuildStatus.IN_PROGRESS);
        var failed = new java.util.HashMap<>(run);
        failed.put("status", "completed");
        failed.put("conclusion", "failure");
        when(github.getWorkflowRun("https://example.test", "stub", "owner", "app", 303L)).thenReturn(failed);
        assertThat(service.reconcileAttempt(owner, attempt.id).status()).isEqualTo(BuildStatus.FAILED);
        verifyNoInteractions(jenkins);
    }

    @Test
    void scheduledJenkinsLookupResolvesQueueAndCommitsParentStatus() {
        var attempt = queued(JENKINS);
        when(jenkins.getQueueItem(any(), eq(42L))).thenAnswer(call -> {
            ProviderConnection connection = call.getArgument(0);
            assertThat(connection.providerType).isEqualTo(ProviderType.JENKINS);
            return Map.of("executable", Map.of("number", 17));
        });
        when(jenkins.getBuildStatus(any(), eq("folder/app"), eq(17)))
                .thenReturn(Map.of("building", false, "result", "SUCCESS", "url", "https://example.test/17"));
        selects.clear();
        service.reconcileScheduledAttempt(attempt.id);
        assertProviderPlan(JENKINS);
        var saved = attempts.findById(attempt.id).orElseThrow();
        assertThat(saved.jenkinsBuildNumber).isEqualTo(17);
        assertThat(saved.providerExecutionUrl).isEqualTo("https://example.test/17");
        assertThat(saved.status).isEqualTo(BuildStatus.SUCCEEDED);
        assertThat(saved.lastReconciledAt).isNotNull();
        assertThat(saved.build.status).isEqualTo(BuildStatus.SUCCEEDED);
        verifyNoInteractions(github, installations);
    }

    @Test
    @EnabledIfSystemProperty(named = "m3.postgres", matches = "true")
    void postgresQueryFailureCannotMasqueradeAsMissingAttempt() {
        var attempt = queued(GITHUB_ACTIONS);
        capture.oversizeNextAttemptQuery = true;
        var error = assertThrows(DataAccessException.class, () -> service.reconcileAttempt(owner, attempt.id));
        assertThat(error.getMostSpecificCause()).isInstanceOfSatisfying(java.sql.SQLException.class,
                cause -> assertThat(cause.getSQLState()).isEqualTo("54011"));
        assertThat(attempts.findById(attempt.id).orElseThrow().lastReconciledAt).isNull();
        verifyNoInteractions(github, installations, jenkins);
    }

    @Test
    void completingAnOlderAttemptLeavesLatestBuildStateAlone() {
        var old = queued(JENKINS);
        Long latestId = new TransactionTemplate(transactions).execute(tx -> {
            var parent = em.find(CicdBuild.class, old.build.id);
            var latest = new CicdBuildAttempt();
            latest.build = parent;
            latest.pipeline = pipeline;
            latest.attemptNumber = 2;
            latest.correlationUuid = UUID.randomUUID().toString();
            latest.executionProvider = JENKINS;
            latest.triggeredBy = owner;
            latest.status = BuildStatus.IN_PROGRESS;
            latest.dispatchStatus = DispatchStatus.DISPATCHED;
            em.persist(latest);
            parent.latestAttemptId = latest.id;
            parent.status = latest.status;
            return latest.id;
        });
        when(jenkins.getQueueItem(any(), eq(42L))).thenReturn(Map.of("cancelled", true));
        assertThat(service.reconcileAttempt(owner, old.id).status()).isEqualTo(BuildStatus.CANCELLED);
        var history = service.listAttemptsForBuild(owner, old.build.id);
        assertThat(history).extracting(row -> row.id()).containsExactly(latestId, old.id);
        assertThat(history.getLast().status()).isEqualTo(BuildStatus.CANCELLED);
        var parent = builds.findById(old.build.id).orElseThrow();
        assertThat(parent.latestAttemptId).isEqualTo(latestId);
        assertThat(parent.status).isEqualTo(BuildStatus.IN_PROGRESS);
    }

    @Test
    void terminalAttemptsAreUnchangedAndMissingOrUnauthorizedLookupsNeverCallProviders() {
        var attempt = queued(JENKINS);
        var outsider = new UserAccount();
        outsider.id = -1L;
        outsider.role = AppRole.DEVOPS_ENGINEER;
        var denied = assertThrows(ResponseStatusException.class, () -> service.reconcileAttempt(outsider, attempt.id));
        assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        var missing = assertThrows(ResponseStatusException.class, () -> service.reconcileAttempt(owner, -1L));
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missing.getReason()).isEqualTo("BuildAttempt not found");
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            var terminal = em.find(CicdBuildAttempt.class, attempt.id);
            terminal.status = BuildStatus.CANCELLED;
            terminal.recoveredBy = owner;
        });
        var dto = service.reconcileAttempt(owner, attempt.id);
        assertThat(dto.status()).isEqualTo(BuildStatus.CANCELLED);
        assertThat(dto.recoveredByUserId()).isEqualTo(owner.userId);
        assertThat(dto.lastReconciledAt()).isNull();
        assertThat(attempts.findById(attempt.id).orElseThrow().lastReconciledAt).isNull();
        verifyNoInteractions(github, installations, jenkins);
    }

    @Test
    void dashboardCountsAllBuildsAndAveragesOnlyPresentLatestDurationsInConstantQueries() {
        var empty = dashboard.getProjectDashboard(owner, project.id);
        assertThat(empty.averageBuildDurationSeconds()).isZero();
        assertThat(empty.pipelineSuccessRatePercent()).isZero();
        int emptyQueryCount = selects.size();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            pipeline = pipeline(GITHUB_ACTIONS);
            build(BuildStatus.SUCCEEDED, 12L);
            build(BuildStatus.FAILED, 17L);
            build(BuildStatus.IN_PROGRESS, null);
            build(BuildStatus.QUEUED, 1234L).build.latestAttemptId = null;
            build(BuildStatus.OUTCOME_UNKNOWN, 999L).build.latestAttemptId = -1L;
            build(BuildStatus.CANCELLED, null);
        });
        selects.clear();
        var summary = dashboard.getProjectDashboard(owner, project.id);
        assertThat(selects).hasSize(emptyQueryCount);
        assertThat(selects).filteredOn(sql -> sql.contains("cicd_build_attempts")).singleElement().asString()
                .startsWith("select avg(").contains("duration_seconds", "latest_attempt_id");
        assertThat(selects).allSatisfy(sql -> assertThat(sql)
                .doesNotContain("repository_integrations", "github_app_installations", "cicd_provider_connections"));
        assertThat(summary.totalBuilds()).isEqualTo(6);
        assertThat(summary.successfulBuilds()).isOne();
        assertThat(summary.failedBuilds()).isOne();
        assertThat(summary.inProgressBuilds()).isEqualTo(2);
        assertThat(summary.unknownOutcomeBuilds()).isOne();
        assertThat(summary.pipelineSuccessRatePercent()).isEqualTo(16.67);
        assertThat(summary.averageBuildDurationSeconds()).isEqualTo(14.5);
        assertThat(summary.providerExecutionCounts()).isEqualTo(Map.of("GITHUB_ACTIONS", 6L, "JENKINS", 0L));
        assertThat(summary.activePipelines()).isOne();
        assertThat(summary.qualityGateSummary()).hasSize(4).containsEntry("UNKNOWN", 0L);
        assertThat(summary.environmentDeploymentCounts()).isEmpty();
        assertThat(new ObjectMapper().writeValueAsString(summary))
                .contains("\"averageBuildDurationSeconds\":14.5", "\"providerExecutionCounts\":");
    }

    private void assertProviderPlan(ExecutionProvider provider) {
        // One routing projection, one provider fetch and (for the manual path) project access.
        // GitHub additionally locks the unchanged snapshot and checks for another run owner.
        assertThat(selects).hasSize(provider == JENKINS ? 2 : 5);
        assertThat(selects.getFirst()).contains("project_id", "execution_provider")
                .doesNotContain("pipeline_configurations");
        String fetch = selects.get(provider == JENKINS ? 1 : 2);
        if (provider == GITHUB_ACTIONS) {
            assertThat(selects.get(3)).contains("for ").doesNotContain(" join ");
            assertThat(selects.getLast()).contains("github_run_id").doesNotContain(" join ");
        }
        assertBounded(provider.name(), fetch, 200);
        assertThat(fetch).contains("cicd_builds", "pipeline_configurations", "cicd_provider_connections")
                .doesNotContain("container_image_repositories", "sonarqube_project_associations");
        if (provider == JENKINS) {
            assertThat(fetch).doesNotContain("repository_integrations", "github_app_installations");
        } else {
            assertThat(fetch).contains("repository_integrations", "github_app_installations");
        }
    }

    private static void assertBounded(String operation, String sql, int maxColumns) {
        int columns = sql.substring(0, sql.indexOf(" from ")).split(",").length;
        assertThat(columns).as("%s SELECT expressions", operation).isLessThan(maxColumns);
    }
}
