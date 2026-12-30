package com.neuroforge.nexus.cicd.service;

import com.neuroforge.nexus.cicd.api.CicdModels.BuildAttemptDto;
import com.neuroforge.nexus.cicd.domain.CicdBuild;
import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DispatchStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import com.neuroforge.nexus.cicd.domain.CicdEnums.PipelineApprovalStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.StageStatus;
import com.neuroforge.nexus.cicd.domain.CicdPipelineStage;
import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import com.neuroforge.nexus.cicd.integration.github.GitHubApiClient;
import com.neuroforge.nexus.cicd.integration.github.GitHubIntegrationService;
import com.neuroforge.nexus.cicd.integration.github.GitHubWorkflowRun;
import com.neuroforge.nexus.cicd.integration.jenkins.JenkinsApiClient;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import com.neuroforge.nexus.cicd.repository.CicdBuildRepository;
import com.neuroforge.nexus.cicd.repository.CicdPipelineStageRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.domain.UserAccount;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Orchestrates Build and BuildAttempt creation, pre-dispatch persistence,
 * provider dispatch (GitHub Actions & Jenkins), deterministic correlation,
 * cancellation, rerun, reconciliation, and operator recovery.
 */
@Service
public class BuildExecutionService {
    private static final Logger logger = LoggerFactory.getLogger(BuildExecutionService.class);
    private static final ObjectMapper json = new ObjectMapper();
    private final CicdBuildRepository builds;
    private final CicdBuildAttemptRepository attempts;
    private final CicdPipelineStageRepository stages;
    private final PipelineService pipelineService;
    private final GitHubIntegrationService gitHubService;
    private final GitHubApiClient gitHubClient;
    private final JenkinsApiClient jenkinsClient;
    private final CicdAccessService access;
    private final CicdAuditService audit;

    public BuildExecutionService(
            CicdBuildRepository builds,
            CicdBuildAttemptRepository attempts,
            CicdPipelineStageRepository stages,
            PipelineService pipelineService,
            GitHubIntegrationService gitHubService,
            GitHubApiClient gitHubClient,
            JenkinsApiClient jenkinsClient,
            CicdAccessService access,
            CicdAuditService audit) {
        this.builds = builds;
        this.attempts = attempts;
        this.stages = stages;
        this.pipelineService = pipelineService;
        this.gitHubService = gitHubService;
        this.gitHubClient = gitHubClient;
        this.jenkinsClient = jenkinsClient;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<CicdBuild> listBuildsByProject(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return builds.findAllByProjectIdOrderByIdDesc(projectId);
    }

    @Transactional(readOnly = true)
    public List<BuildAttemptDto> listAttemptsForBuild(UserAccount actor, Long buildId) {
        CicdBuild build = getBuildEntity(buildId);
        access.requireProjectAccess(actor, build.project.id);
        return attempts.findAllByBuildIdOrderByAttemptNumberDesc(buildId).stream()
                .map(BuildAttemptDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<CicdPipelineStage> listStagesForAttempt(UserAccount actor, Long attemptId) {
        CicdBuildAttempt attempt = getAttemptEntity(attemptId);
        access.requireProjectAccess(actor, attempt.build.project.id);
        return stages.findAllByBuildAttemptIdOrderByStageOrderAscIdAsc(attemptId);
    }

    @Transactional
    public BuildAttemptDto triggerBuild(
            UserAccount actor,
            Long pipelineId,
            String branchOverride,
            Map<String, Object> inputParameters) {
        PipelineConfiguration pipeline = pipelineService.getPipelineEntity(pipelineId);
        access.requireBuildOperationAuthority(actor, pipeline.project.id);

        if (pipeline.approvalStatus != PipelineApprovalStatus.APPROVED || !pipeline.enabled) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Pipeline must be APPROVED and enabled before triggering builds");
        }
        if (pipeline.repositoryIntegration.status != RepositoryStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Repository integration is not ACTIVE");
        }

        return prepare(actor, pipeline, branchOverride, inputParameters, false);
    }

    @Transactional
    public BuildAttemptDto prepareAnalysis(UserAccount actor, PipelineConfiguration pipeline) {
        access.requireBuildOperationAuthority(actor, pipeline.project.id);
        return prepare(actor, pipeline, pipeline.branch, Map.of(), true);
    }

    public static boolean analysisOnly(PipelineConfiguration p) {
        return p.executionProvider == ExecutionProvider.GITHUB_ACTIONS
                ? "neuroforge-code-analysis.yml".equals(GitHubApiClient.workflowIdentifier(p.workflowOrJobIdentifier))
                : JenkinsApiClient.ANALYSIS_JOB.equals(p.workflowOrJobIdentifier);
    }

    private BuildAttemptDto prepare(UserAccount actor, PipelineConfiguration pipeline, String branchOverride,
            Map<String, Object> inputParameters, boolean standalone) {
        if (analysisOnly(pipeline) != standalone || pipeline.approvalStatus != PipelineApprovalStatus.APPROVED
                || !pipeline.enabled || pipeline.repositoryIntegration.status != RepositoryStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Choose an enabled, approved pipeline for this operation");
        }
        Map<String, Object> mergedParams = standalone ? Map.of() : mergeAndValidateParameters(pipeline, inputParameters);
        String targetBranch = (branchOverride != null && !branchOverride.isBlank())
                ? branchOverride.trim()
                : pipeline.branch;

        int nextBuildNumber = builds.findMaxBuildNumberByPipelineId(pipeline.id) + 1;
        CicdBuild build = new CicdBuild();
        build.project = pipeline.project;
        build.pipeline = pipeline;
        build.buildNumber = nextBuildNumber;
        build.branch = targetBranch;
        build.status = BuildStatus.QUEUED;
        build.triggeredBy = actor;
        build = builds.save(build);

        CicdBuildAttempt attempt = createAndPersistAttempt(build, pipeline, actor, mergedParams);
        build.latestAttemptId = attempt.id;
        builds.save(build);

        if (!standalone) dispatchAttempt(attempt, pipeline, targetBranch, mergedParams);
        audit.record("BUILD_TRIGGERED", actor, "BUILD_ATTEMPT", attempt.id.toString(),
                Map.of("buildId", build.id, "correlationUuid", attempt.correlationUuid,
                        "provider", pipeline.executionProvider.name(), "dispatchStatus", attempt.dispatchStatus.name()));
        return BuildAttemptDto.from(attempt);
    }

    @Transactional
    public BuildAttemptDto rerunBuild(UserAccount actor, Long buildId) {
        CicdBuild build = builds.findByIdForUpdate(buildId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Build not found"));
        access.requireBuildOperationAuthority(actor, build.project.id);
        PipelineConfiguration pipeline = build.pipeline;
        if (analysisOnly(pipeline)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Start a new standalone analysis");
        if (pipeline.approvalStatus != PipelineApprovalStatus.APPROVED || !pipeline.enabled) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Pipeline must remain APPROVED and enabled to rerun");
        }

        List<CicdBuildAttempt> prior = attempts.findAllByBuildIdOrderByAttemptNumberDesc(build.id);
        if (!prior.isEmpty()) {
            CicdBuildAttempt latest = prior.getFirst();
            if (latest.evidenceContext != null && "STANDALONE".equals(latest.evidenceContext.get("origin"))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Start a new standalone analysis");
            }
            if (!isTerminal(latest.status)
                    || latest.dispatchStatus == DispatchStatus.PENDING_DISPATCH
                    || latest.dispatchStatus == DispatchStatus.DISPATCH_UNCERTAIN) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "The latest build attempt is still active or has an unresolved dispatch outcome; reconcile it before rerunning");
            }
        }
        Map<String, Object> params = prior.isEmpty() ? pipeline.defaultParameters : prior.getFirst().inputParameters;

        CicdBuildAttempt attempt = createAndPersistAttempt(build, pipeline, actor, params);
        build.latestAttemptId = attempt.id;
        build.status = BuildStatus.QUEUED;
        builds.save(build);

        dispatchAttempt(attempt, pipeline, build.branch, params);
        audit.record("BUILD_RERUN_TRIGGERED", actor, "BUILD_ATTEMPT", attempt.id.toString(),
                Map.of("buildId", build.id, "attemptNumber", attempt.attemptNumber,
                        "correlationUuid", attempt.correlationUuid));
        return BuildAttemptDto.from(attempt);
    }

    @Transactional
    public BuildAttemptDto cancelAttempt(UserAccount actor, Long attemptId) {
        CicdBuildAttempt attempt = getAttemptEntity(attemptId);
        access.requireBuildOperationAuthority(actor, attempt.build.project.id);

        if (isTerminal(attempt.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Build attempt is already in terminal state " + attempt.status);
        }

        if (attempt.executionProvider == ExecutionProvider.GITHUB_ACTIONS && attempt.githubRunId != null) {
            String token = gitHubService.getInstallationToken(attempt.pipeline.repositoryIntegration.githubInstallation);
            var repo = attempt.pipeline.repositoryIntegration;
            gitHubClient.cancelWorkflowRun(
                    repo.githubInstallation.connection.baseUrl, token, repo.ownerName, repo.repoName, attempt.githubRunId);
        } else if (attempt.executionProvider == ExecutionProvider.JENKINS && attempt.pipeline.providerConnection != null) {
            if (attempt.jenkinsBuildNumber != null) {
                jenkinsClient.stopBuild(
                        attempt.pipeline.providerConnection,
                        attempt.pipeline.workflowOrJobIdentifier,
                        attempt.jenkinsBuildNumber);
            } else if (attempt.jenkinsQueueId != null) {
                jenkinsClient.cancelQueueItem(attempt.pipeline.providerConnection, attempt.jenkinsQueueId);
            }
        }

        attempt.status = BuildStatus.CANCELLED;
        attempt.completedAt = LocalDateTime.now();
        attempt.durationSeconds = computeDuration(attempt.startedAt, attempt.completedAt);
        attempt = attempts.save(attempt);

        CicdBuild build = attempt.build;
        build.status = BuildStatus.CANCELLED;
        builds.save(build);

        audit.record("BUILD_ATTEMPT_CANCELLED", actor, "BUILD_ATTEMPT", attempt.id.toString(),
                Map.of("buildId", build.id));
        return BuildAttemptDto.from(attempt);
    }

    @Transactional
    public BuildAttemptDto reconcileAttempt(UserAccount actor, Long attemptId) {
        var target = reconciliationTarget(attemptId);
        access.requireProjectAccess(actor, target.getProjectId());
        return BuildAttemptDto.from(reconcile(attemptId, target.getProvider()));
    }

    @Transactional
    void reconcileScheduledAttempt(Long attemptId) {
        reconcile(attemptId, reconciliationTarget(attemptId).getProvider());
    }

    private CicdBuildAttemptRepository.ReconciliationTarget reconciliationTarget(Long attemptId) {
        return attempts.findReconciliationTarget(attemptId)
                .orElseThrow(BuildExecutionService::attemptNotFound);
    }

    private CicdBuildAttempt reconcile(Long attemptId, ExecutionProvider provider) {
        var result = switch (provider) {
            case GITHUB_ACTIONS -> attempts.findForGitHubReconciliation(attemptId);
            case JENKINS -> attempts.findForJenkinsReconciliation(attemptId);
        };
        CicdBuildAttempt attempt = result.orElseThrow(BuildExecutionService::attemptNotFound);
        if (isTerminal(attempt.status)) {
            return attempt;
        }
        if (attempt.executionProvider == ExecutionProvider.GITHUB_ACTIONS) {
            try {
                reconcileGitHubAttempt(attempt);
            } catch (RestClientException ex) {
                int status = ex instanceof RestClientResponseException response ? response.getStatusCode().value() : 0;
                logGitHub(attempt, "provider_error", status);
                if (status == 404) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "GitHub workflow or run is not visible. Check access and retry reconciliation.");
                }
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        status == 401 || status == 403
                                ? "GitHub denied access. Check the installation permissions and rate limit."
                                : "GitHub run details are unavailable. Retry reconciliation.");
            } catch (ResponseStatusException ex) {
                logGitHub(attempt, "incomplete", ex.getStatusCode().value());
                throw ex;
            }
        } else if (attempt.executionProvider == ExecutionProvider.JENKINS) {
            reconcileJenkinsAttempt(attempt);
        }
        attempt.lastReconciledAt = LocalDateTime.now();
        attempt = attempts.save(attempt);
        syncParentBuildStatus(attempt);
        return attempt;
    }

    @Transactional
    public BuildAttemptDto recoverAttempt(
            UserAccount actor, Long attemptId, BuildStatus resolvedStatus, String resolutionNote) {
        CicdBuildAttempt attempt = getAttemptEntity(attemptId);
        access.requireBuildRecoveryAuthority(actor, attempt.build.project.id);

        if (attempt.status != BuildStatus.OUTCOME_UNKNOWN && attempt.dispatchStatus != DispatchStatus.DISPATCH_UNCERTAIN) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Operator recovery is only applicable to OUTCOME_UNKNOWN or DISPATCH_UNCERTAIN attempts");
        }
        if (resolvedStatus == null || resolvedStatus == BuildStatus.QUEUED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid resolved status is required");
        }

        attempt.status = resolvedStatus;
        attempt.failureReason = resolutionNote;
        attempt.recoveredBy = actor;
        attempt.recoveredAt = LocalDateTime.now();
        if (isTerminal(resolvedStatus) && attempt.completedAt == null) {
            attempt.completedAt = LocalDateTime.now();
            attempt.durationSeconds = computeDuration(attempt.startedAt, attempt.completedAt);
        }
        attempt = attempts.save(attempt);
        syncParentBuildStatus(attempt);

        audit.record("BUILD_ATTEMPT_RECOVERED", actor, "BUILD_ATTEMPT", attempt.id.toString(),
                Map.of("resolvedStatus", resolvedStatus.name()));
        return BuildAttemptDto.from(attempt);
    }

    private CicdBuildAttempt createAndPersistAttempt(
            CicdBuild build, PipelineConfiguration pipeline, UserAccount actor, Map<String, Object> params) {
        int nextAttempt = attempts.findMaxAttemptNumberByBuildId(build.id) + 1;
        CicdBuildAttempt attempt = new CicdBuildAttempt();
        attempt.build = build;
        attempt.pipeline = pipeline;
        attempt.attemptNumber = nextAttempt;
        attempt.correlationUuid = UUID.randomUUID().toString();
        attempt.executionProvider = pipeline.executionProvider;
        attempt.dispatchStatus = DispatchStatus.PENDING_DISPATCH;
        attempt.status = BuildStatus.QUEUED;
        attempt.inputParameters = params;
        if (pipeline.sonarqubeAssociation != null || pipeline.imageRepository != null) {
            if (!build.branch.equals(pipeline.branch)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Evidence requires the approved branch");
            }
            var repo = pipeline.repositoryIntegration;
            if (repo.githubInstallation == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A linked GitHub repository is required for revision verification");
            }
            String token = gitHubService.getInstallationToken(repo.githubInstallation);
            String sha = gitHubClient.branchRevision(repo.githubInstallation.connection.baseUrl, token,
                    repo.ownerName, repo.repoName, build.branch);
            if (build.commitSha != null && !build.commitSha.equals(sha)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Branch changed. Start a new build");
            }
            build.commitSha = sha;
            try {
                attempt.evidenceContext = ExecutionEvidence.context(pipeline, sha);
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Check the approved provider and repository associations");
            }
            attempt.sonarEvidenceClosed = pipeline.sonarqubeAssociation == null;
            attempt.ociEvidenceClosed = pipeline.imageRepository == null;
            attempt.evidenceUntil = LocalDateTime.now().plusHours(2);
        }
        attempt.triggeredBy = actor;
        return attempts.saveAndFlush(attempt);
    }

    @Transactional
    public void dispatchAnalysis(Long id) {
        if (attempts.lockEvidence(id).isEmpty()) return;
        CicdBuildAttempt attempt = getAttemptEntity(id);
        var p = attempt.pipeline;
        if (attempt.dispatchStatus != DispatchStatus.PENDING_DISPATCH || !analysisOnly(p)
                || !ExecutionEvidence.context(p, attempt.build.commitSha).equals(attempt.evidenceContext)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Analysis configuration changed");
        }
        String key = p.executionProvider == ExecutionProvider.JENKINS ? "REVISION" : "revision";
        dispatchAttempt(attempt, p, attempt.build.branch, Map.of(key, attempt.build.commitSha));
    }

    private void dispatchAttempt(
            CicdBuildAttempt attempt,
            PipelineConfiguration pipeline,
            String branch,
            Map<String, Object> params) {
        Map<String, Object> providerInputs = new LinkedHashMap<>();
        if (params != null) {
            providerInputs.putAll(params);
        }
        providerInputs.put("neuroforge_correlation_uuid", attempt.correlationUuid);

        try {
            if (pipeline.executionProvider == ExecutionProvider.GITHUB_ACTIONS) {
                var repo = pipeline.repositoryIntegration;
                if (repo.githubInstallation == null) {
                    throw new ResponseStatusException(
                            HttpStatus.PRECONDITION_FAILED,
                            "GitHub App installation is not linked to this repository");
                }
                String token = gitHubService.getInstallationToken(repo.githubInstallation);
                var response = gitHubClient.dispatchWorkflow(
                        repo.githubInstallation.connection.baseUrl,
                        token,
                        repo.ownerName,
                        repo.repoName,
                        pipeline.workflowOrJobIdentifier,
                        branch,
                        providerInputs);
                attempt.dispatchStatus = DispatchStatus.DISPATCHED;
                attempt.startedAt = LocalDateTime.now();
                Long id = response == null ? null : GitHubWorkflowRun.positiveId(response.get("workflow_run_id"));
                if (id != null && attempts.findIdsByGithubRunId(id).isEmpty()) {
                    attempt.githubRunId = id;
                    attempt.providerExecutionUrl = GitHubWorkflowRun.url(attempt, id);
                }
                logGitHub(attempt, attempt.githubRunId == null ? "accepted_pending_identity" : "accepted_with_id", null);
            } else {
                if (pipeline.providerConnection == null) {
                    throw new ResponseStatusException(
                            HttpStatus.PRECONDITION_FAILED,
                            "Jenkins connection is not configured on this pipeline");
                }
                Map<String, Object> jenkinsParams = new LinkedHashMap<>();
                if (params != null) {
                    jenkinsParams.putAll(params);
                }
                jenkinsParams.put("NEUROFORGE_CORRELATION_UUID", attempt.correlationUuid);
                Long queueId = jenkinsClient.triggerJob(
                        pipeline.providerConnection, pipeline.workflowOrJobIdentifier, jenkinsParams);
                attempt.jenkinsQueueId = queueId;
                attempt.dispatchStatus = queueId != null ? DispatchStatus.DISPATCHED : DispatchStatus.DISPATCH_UNCERTAIN;
                if (queueId == null) {
                    attempt.status = BuildStatus.OUTCOME_UNKNOWN;
                }
                attempt.startedAt = LocalDateTime.now();
            }
        } catch (RestClientResponseException ex) {
            attempt.dispatchStatus = DispatchStatus.DISPATCH_FAILED;
            attempt.status = BuildStatus.FAILED;
            attempt.failureReason = "Provider rejected dispatch with HTTP " + ex.getStatusCode().value();
            logger.warn(
                    "Provider dispatch rejected: attemptId={} correlationUuid={} provider={} status={} requestId={} diagnostic={}",
                    attempt.id,
                    attempt.correlationUuid,
                    pipeline.executionProvider,
                    ex.getStatusCode().value(),
                    ex.getResponseHeaders() == null
                            ? null
                            : sanitizeProviderText(ex.getResponseHeaders().getFirst("X-GitHub-Request-Id")),
                    safeProviderDiagnostic(ex.getResponseBodyAsString()));
            attempt.completedAt = LocalDateTime.now();
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            // Network timeout / uncertain outcome: NEVER blindly retry!
            attempt.dispatchStatus = DispatchStatus.DISPATCH_UNCERTAIN;
            attempt.status = BuildStatus.OUTCOME_UNKNOWN;
            attempt.failureReason = "Uncertain dispatch outcome. Reconcile before retrying.";
            if (pipeline.executionProvider == ExecutionProvider.GITHUB_ACTIONS) {
                logGitHub(attempt, "dispatch_uncertain", null);
            }
        }
        attempts.save(attempt);
        syncParentBuildStatus(attempt);
    }

    public static String safeProviderDiagnostic(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return "No provider response body";
        }
        try {
            JsonNode root = json.readTree(responseBody);
            String message = root.path("message").asText("");
            JsonNode errors = root.path("errors");
            String diagnostic = message;
            if (errors.isArray()) {
                for (JsonNode error : errors) {
                    String safeError = List.of("resource", "field", "code", "message").stream()
                            .filter(error::hasNonNull)
                            .map(key -> key + "=" + error.path(key).asText(""))
                            .collect(java.util.stream.Collectors.joining(","));
                    if (!safeError.isBlank()) {
                        diagnostic = diagnostic.isBlank() ? safeError : diagnostic + "; " + safeError;
                    }
                }
            }
            if (!diagnostic.isBlank()) {
                return sanitizeProviderText(diagnostic);
            }
        } catch (Exception ignored) {
            // Provider diagnostics are optional; malformed responses must not affect dispatch state handling.
        }
        return "Provider returned an unrecognized error response";
    }

    private static String sanitizeProviderText(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String sanitized = text
                .replaceAll("(?i)(bearer\\s+)[a-z0-9._~+/=-]+", "$1[REDACTED]")
                .replaceAll("(?i)(token|secret|password|authorization|private[_ -]?key)(\\\"?\\s*[:=]\\s*\\\"?)[^\\\",}\\s]+", "$1$2[REDACTED]")
                .replaceAll("[\\r\\n\\t]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return sanitized.length() <= 1000 ? sanitized : sanitized.substring(0, 1000);
    }

    private static void logGitHub(CicdBuildAttempt attempt, String outcome, Integer httpStatus) {
        logger.info("attemptId={} correlationUuid={} provider={} githubRunId={} runAttempt={} outcome={} status={} httpStatus={}",
                attempt.id, attempt.correlationUuid, attempt.executionProvider, attempt.githubRunId,
                attempt.githubRunAttempt, outcome, attempt.status, httpStatus);
    }

    private void reconcileGitHubAttempt(CicdBuildAttempt attempt) {
        var repo = attempt.pipeline.repositoryIntegration;
        if (repo.githubInstallation == null || repo.status != RepositoryStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "GitHub repository or installation is inactive.");
        }
        String token = gitHubService.getInstallationToken(repo.githubInstallation);
        String base = repo.githubInstallation.connection.baseUrl;
        Long id = attempt.githubRunId;
        if (id == null) {
            var since = attempt.createdAt.atZone(ZoneId.systemDefault()).minusMinutes(5).toInstant()
                    .truncatedTo(ChronoUnit.SECONDS);
            var ids = gitHubClient.listWorkflowRuns(base, token, repo.ownerName, repo.repoName,
                            attempt.pipeline.workflowOrJobIdentifier, attempt.build.branch, since).stream()
                    .filter(run -> GitHubWorkflowRun.matches(attempt, run))
                    .map(run -> GitHubWorkflowRun.positiveId(run.get("id")))
                    .distinct().toList();
            if (ids.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "No matching GitHub run is visible yet. Retry reconciliation or check the workflow run-name.");
            }
            if (ids.size() != 1 || ids.getFirst() == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "GitHub run identity is missing or ambiguous. No attempt was changed.");
            }
            id = ids.getFirst();
        }
        var details = gitHubClient.getWorkflowRun(base, token, repo.ownerName, repo.repoName, id);
        var verified = GitHubWorkflowRun.verified(attempt, details);
        if (verified == null || verified.id() != id || !applyGitHubRun(attempt, verified)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "GitHub run identity or status could not be confirmed. Retry reconciliation.");
        }
        logGitHub(attempt, "provider_state_verified", null);
    }

    boolean applyGitHubRun(CicdBuildAttempt attempt, GitHubWorkflowRun run) {
        if (isTerminal(attempt.status) || attempts.lockUnchangedAttempt(attempt.id, attempt.status,
                attempt.githubRunId, attempt.githubRunAttempt).isEmpty()) {
            return false;
        }
        if (attempts.findIdsByGithubRunId(run.id()).stream().anyMatch(id -> !id.equals(attempt.id))) {
            return false;
        }
        attempt.githubRunId = run.id();
        attempt.githubRunAttempt = run.number();
        attempt.providerExecutionUrl = GitHubWorkflowRun.url(attempt, run.id());
        if (attempt.dispatchStatus == DispatchStatus.DISPATCH_UNCERTAIN) {
            attempt.failureReason = null;
        }
        attempt.dispatchStatus = DispatchStatus.DISPATCHED;
        // A newer provider rerun or previously uncertain dispatch may legitimately be queued.
        if (run.status() == BuildStatus.QUEUED) {
            attempt.status = BuildStatus.QUEUED;
        } else {
            applyMonotonicStatus(attempt, run.status());
        }
        return true;
    }

    private void reconcileJenkinsAttempt(CicdBuildAttempt attempt) {
        var conn = attempt.pipeline.providerConnection;
        if (conn == null) {
            return;
        }
        if (attempt.jenkinsBuildNumber == null && attempt.jenkinsQueueId != null) {
            Map<String, Object> queueItem = jenkinsClient.getQueueItem(conn, attempt.jenkinsQueueId);
            if (queueItem != null && queueItem.get("executable") instanceof Map<?, ?> exec) {
                Object num = exec.get("number");
                if (num != null) {
                    attempt.jenkinsBuildNumber = Integer.valueOf(String.valueOf(num));
                }
                if (exec.get("url") != null) {
                    attempt.providerExecutionUrl = String.valueOf(exec.get("url"));
                }
            } else if (queueItem != null && Boolean.TRUE.equals(queueItem.get("cancelled"))) {
                applyMonotonicStatus(attempt, BuildStatus.CANCELLED);
                return;
            }
        }
        if (attempt.jenkinsBuildNumber != null) {
            Map<String, Object> buildInfo = jenkinsClient.getBuildStatus(
                    conn, attempt.pipeline.workflowOrJobIdentifier, attempt.jenkinsBuildNumber);
            if (buildInfo != null) {
                boolean building = Boolean.TRUE.equals(buildInfo.get("building"));
                String result = buildInfo.get("result") == null ? null : String.valueOf(buildInfo.get("result"));
                if (buildInfo.get("url") != null) {
                    attempt.providerExecutionUrl = String.valueOf(buildInfo.get("url"));
                }
                BuildStatus mapped = building ? BuildStatus.IN_PROGRESS : mapJenkinsResult(result);
                applyMonotonicStatus(attempt, mapped);
            }
        }
    }

    public static void applyMonotonicStatus(CicdBuildAttempt attempt, BuildStatus incoming) {
        if (incoming == null || isTerminal(attempt.status)) {
            return;
        }
        if (attempt.status == BuildStatus.QUEUED && incoming != BuildStatus.QUEUED) {
            attempt.status = incoming;
            if (attempt.startedAt == null) {
                attempt.startedAt = LocalDateTime.now();
            }
        } else if (attempt.status == BuildStatus.IN_PROGRESS && incoming != BuildStatus.QUEUED) {
            attempt.status = incoming;
        } else if (attempt.status == BuildStatus.OUTCOME_UNKNOWN && incoming != BuildStatus.QUEUED) {
            attempt.status = incoming;
        }
        if (isTerminal(attempt.status) && attempt.completedAt == null) {
            attempt.completedAt = LocalDateTime.now();
            attempt.durationSeconds = computeDuration(attempt.startedAt, attempt.completedAt);
        }
    }

    public void syncParentBuildStatus(CicdBuildAttempt attempt) {
        CicdBuild build = attempt.build;
        if (build.latestAttemptId == null || build.latestAttemptId.equals(attempt.id)) {
            build.status = attempt.status;
            builds.save(build);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mergeAndValidateParameters(
            PipelineConfiguration pipeline, Map<String, Object> provided) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (pipeline.defaultParameters != null) {
            merged.putAll(pipeline.defaultParameters);
        }
        if (provided != null) {
            merged.putAll(provided);
        }
        if (pipeline.inputSchema != null && pipeline.inputSchema.get("required") instanceof List<?> requiredFields) {
            for (Object req : requiredFields) {
                String key = String.valueOf(req);
                if (!merged.containsKey(key) || merged.get(key) == null || String.valueOf(merged.get(key)).isBlank()) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Missing required pipeline parameter: " + key);
                }
            }
        }
        return merged;
    }

    private static BuildStatus mapJenkinsResult(String result) {
        if (result == null) {
            return BuildStatus.IN_PROGRESS;
        }
        return switch (result.toUpperCase()) {
            case "SUCCESS" -> BuildStatus.SUCCEEDED;
            case "ABORTED" -> BuildStatus.CANCELLED;
            case "FAILURE", "UNSTABLE" -> BuildStatus.FAILED;
            default -> BuildStatus.OUTCOME_UNKNOWN;
        };
    }

    private static boolean isTerminal(BuildStatus status) {
        return status == BuildStatus.SUCCEEDED
                || status == BuildStatus.FAILED
                || status == BuildStatus.CANCELLED;
    }

    private static Long computeDuration(LocalDateTime start, LocalDateTime end) {
        return computeDuration(start, end, java.time.ZoneId.systemDefault());
    }

    static Long computeDuration(LocalDateTime start, LocalDateTime end, java.time.ZoneId zone) {
        if (start == null || end == null) {
            return null;
        }
        return Math.max(0L, Duration.between(
                start.atZone(zone), end.atZone(zone)).getSeconds());
    }

    public CicdBuild getBuildEntity(Long buildId) {
        return builds.findById(buildId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Build not found"));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAttemptLogs(UserAccount actor, Long attemptId) {
        CicdBuildAttempt attempt = getAttemptEntity(attemptId);
        access.requireProjectAccess(actor, attempt.build.project.id);
        if (attempt.executionProvider != ExecutionProvider.JENKINS) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Console log retrieval is only supported for JENKINS attempts");
        }
        if (attempt.jenkinsBuildNumber == null) {
            return Map.of(
                    "attemptId", attempt.id,
                    "available", false,
                    "message", "Jenkins build number is not yet assigned",
                    "logs", "");
        }
        PipelineConfiguration pipeline = attempt.build.pipeline;
        if (pipeline.providerConnection == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Jenkins connection is not configured");
        }
        try {
            String logs = jenkinsClient.getConsoleLog(
                    pipeline.providerConnection, pipeline.workflowOrJobIdentifier, attempt.jenkinsBuildNumber);
            return Map.of(
                    "attemptId", attempt.id,
                    "buildNumber", attempt.jenkinsBuildNumber,
                    "available", true,
                    "logs", logs);
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to retrieve Jenkins console logs: " + ex.getClass().getSimpleName());
        }
    }

    private CicdBuildAttempt getAttemptEntity(Long attemptId) {
        return attempts.findById(attemptId).orElseThrow(BuildExecutionService::attemptNotFound);
    }

    private static ResponseStatusException attemptNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "BuildAttempt not found");
    }

    @Transactional
    public CicdPipelineStage upsertStage(
            Long attemptId, String stageName, int stageOrder, StageStatus status, String errorMessage) {
        CicdBuildAttempt attempt = getAttemptEntity(attemptId);
        CicdPipelineStage stage = stages.findByBuildAttemptIdAndStageName(attemptId, stageName)
                .orElseGet(() -> {
                    CicdPipelineStage s = new CicdPipelineStage();
                    s.buildAttempt = attempt;
                    s.stageName = stageName;
                    s.stageOrder = stageOrder;
                    return s;
                });
        stage.status = status;
        if (status == StageStatus.IN_PROGRESS && stage.startedAt == null) {
            stage.startedAt = LocalDateTime.now();
        }
        if ((status == StageStatus.SUCCEEDED || status == StageStatus.FAILED || status == StageStatus.CANCELLED)
                && stage.completedAt == null) {
            stage.completedAt = LocalDateTime.now();
            stage.durationSeconds = computeDuration(stage.startedAt, stage.completedAt);
        }
        if (errorMessage != null) {
            stage.errorMessage = errorMessage;
        }
        return stages.save(stage);
    }
}
