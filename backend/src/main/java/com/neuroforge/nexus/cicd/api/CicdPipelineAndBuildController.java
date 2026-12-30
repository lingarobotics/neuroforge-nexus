package com.neuroforge.nexus.cicd.api;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.cicd.api.CicdModels.BuildAttemptDto;
import com.neuroforge.nexus.cicd.api.CicdModels.BuildDto;
import com.neuroforge.nexus.cicd.api.CicdModels.CreatePipelineRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.PipelineDto;
import com.neuroforge.nexus.cicd.api.CicdModels.PipelineRevisionDto;
import com.neuroforge.nexus.cicd.api.CicdModels.PipelineStageDto;
import com.neuroforge.nexus.cicd.api.CicdModels.RecoverAttemptRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.TriggerBuildRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.UpdatePipelineRequest;
import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import com.neuroforge.nexus.cicd.service.BuildExecutionService;
import com.neuroforge.nexus.cicd.service.CicdDashboardService;
import com.neuroforge.nexus.cicd.service.CicdDashboardService.DashboardSummary;
import com.neuroforge.nexus.cicd.service.PipelineService;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/cicd")
public class CicdPipelineAndBuildController {
    private final PipelineService pipelines;
    private final BuildExecutionService builds;
    private final CicdDashboardService dashboard;
    private final AccessService access;

    public CicdPipelineAndBuildController(
            PipelineService pipelines,
            BuildExecutionService builds,
            CicdDashboardService dashboard,
            AccessService access) {
        this.pipelines = pipelines;
        this.builds = builds;
        this.dashboard = dashboard;
        this.access = access;
    }

    @GetMapping("/projects/{projectId}/dashboard")
    public ApiResponse<DashboardSummary> getDashboard(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("CI/CD project dashboard", dashboard.getProjectDashboard(actor, projectId));
    }

    @GetMapping("/projects/{projectId}/pipelines")
    public ApiResponse<List<PipelineDto>> listPipelines(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("Project pipelines",
                pipelines.listByProject(actor, projectId).stream().map(PipelineDto::from).toList());
    }

    @PostMapping("/projects/{projectId}/pipelines")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<PipelineDto> createPipeline(
            Authentication authentication,
            @PathVariable Long projectId,
            @Valid @RequestBody CreatePipelineRequest request) {
        UserAccount actor = activeUser(authentication);
        PipelineConfiguration created = pipelines.create(
                actor, projectId, request.repositoryIntegrationId(), request.name(),
                request.executionProvider(), request.providerConnectionId(),
                request.workflowOrJobIdentifier(), request.discoveryMode(),
                request.branch(), request.folderPath(), request.inputSchema(),
                request.defaultParameters(), request.qualityGatePolicy(),
                request.sonarqubeAssociationId(), request.imageRepositoryId());
        return response("Pipeline created", PipelineDto.from(created));
    }

    @GetMapping("/pipelines/{pipelineId}")
    public ApiResponse<PipelineDto> getPipeline(
            Authentication authentication,
            @PathVariable Long pipelineId) {
        UserAccount actor = activeUser(authentication);
        return response("Pipeline details", PipelineDto.from(pipelines.getById(actor, pipelineId)));
    }

    @PatchMapping("/pipelines/{pipelineId}")
    public ApiResponse<PipelineDto> updatePipeline(
            Authentication authentication,
            @PathVariable Long pipelineId,
            @RequestBody UpdatePipelineRequest request) {
        UserAccount actor = activeUser(authentication);
        PipelineConfiguration updated = pipelines.update(
                actor, pipelineId, request.branch(), request.workflowOrJobIdentifier(),
                request.folderPath(), request.inputSchema(), request.defaultParameters(),
                request.qualityGatePolicy(), request.sonarqubeAssociationId(),
                request.imageRepositoryId(), request.changeSummary());
        return response("Pipeline updated", PipelineDto.from(updated));
    }

    @GetMapping("/pipelines/{pipelineId}/revisions")
    public ApiResponse<List<PipelineRevisionDto>> listRevisions(
            Authentication authentication,
            @PathVariable Long pipelineId) {
        UserAccount actor = activeUser(authentication);
        return response("Pipeline revisions",
                pipelines.listRevisions(actor, pipelineId).stream().map(PipelineRevisionDto::from).toList());
    }

    @PostMapping("/pipelines/{pipelineId}/approve")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<PipelineDto> approvePipeline(
            Authentication authentication,
            @PathVariable Long pipelineId,
            @RequestParam(defaultValue = "true") boolean enableImmediately) {
        UserAccount actor = activeUser(authentication);
        return response("Pipeline approved",
                PipelineDto.from(pipelines.approve(actor, pipelineId, enableImmediately)));
    }

    @PostMapping("/pipelines/{pipelineId}/enabled")
    public ApiResponse<PipelineDto> togglePipeline(
            Authentication authentication,
            @PathVariable Long pipelineId,
            @RequestParam boolean enabled) {
        UserAccount actor = activeUser(authentication);
        return response("Pipeline enablement updated",
                PipelineDto.from(pipelines.setEnabled(actor, pipelineId, enabled)));
    }

    // --- Builds & BuildAttempts ---

    @GetMapping("/projects/{projectId}/builds")
    public ApiResponse<List<BuildDto>> listBuilds(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("Project builds",
                builds.listBuildsByProject(actor, projectId).stream().map(BuildDto::from).toList());
    }

    @PostMapping("/pipelines/{pipelineId}/trigger")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<BuildAttemptDto> triggerBuild(
            Authentication authentication,
            @PathVariable Long pipelineId,
            @RequestBody(required = false) TriggerBuildRequest request) {
        UserAccount actor = activeUser(authentication);
        String branch = request == null ? null : request.branchOverride();
        var params = request == null ? null : request.inputParameters();
        var attempt = builds.triggerBuild(actor, pipelineId, branch, params);
        return response("Build attempt created with dispatch status " + attempt.dispatchStatus() + ".", attempt);
    }

    @GetMapping("/builds/{buildId}/attempts")
    public ApiResponse<List<BuildAttemptDto>> listBuildAttempts(
            Authentication authentication,
            @PathVariable Long buildId) {
        UserAccount actor = activeUser(authentication);
        return response("Build attempts", builds.listAttemptsForBuild(actor, buildId));
    }

    @PostMapping("/builds/{buildId}/rerun")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<BuildAttemptDto> rerunBuild(
            Authentication authentication,
            @PathVariable Long buildId) {
        UserAccount actor = activeUser(authentication);
        var attempt = builds.rerunBuild(actor, buildId);
        return response("Rerun attempt created with dispatch status " + attempt.dispatchStatus() + ".", attempt);
    }

    @GetMapping("/attempts/{attemptId}/stages")
    public ApiResponse<List<PipelineStageDto>> listAttemptStages(
            Authentication authentication,
            @PathVariable Long attemptId) {
        UserAccount actor = activeUser(authentication);
        return response("Attempt stages",
                builds.listStagesForAttempt(actor, attemptId).stream().map(PipelineStageDto::from).toList());
    }

    @GetMapping("/attempts/{attemptId}/logs")
    public ApiResponse<Map<String, Object>> getAttemptLogs(
            Authentication authentication,
            @PathVariable Long attemptId) {
        UserAccount actor = activeUser(authentication);
        return response("Attempt console logs", builds.getAttemptLogs(actor, attemptId));
    }

    @PostMapping("/attempts/{attemptId}/cancel")
    public ApiResponse<BuildAttemptDto> cancelAttempt(
            Authentication authentication,
            @PathVariable Long attemptId) {
        UserAccount actor = activeUser(authentication);
        return response("Build attempt cancelled", builds.cancelAttempt(actor, attemptId));
    }

    @PostMapping("/attempts/{attemptId}/reconcile")
    public ApiResponse<BuildAttemptDto> reconcileAttempt(
            Authentication authentication,
            @PathVariable Long attemptId) {
        UserAccount actor = activeUser(authentication);
        var result = builds.reconcileAttempt(actor, attemptId);
        return response("Build attempt status is " + result.status() + ".", result);
    }

    @PostMapping("/attempts/{attemptId}/recover")
    public ApiResponse<BuildAttemptDto> recoverAttempt(
            Authentication authentication,
            @PathVariable Long attemptId,
            @Valid @RequestBody RecoverAttemptRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Build attempt recovered",
                builds.recoverAttempt(actor, attemptId, request.resolvedStatus(), request.resolutionNote()));
    }

    private UserAccount activeUser(Authentication authentication) {
        return access.currentUser(authentication)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No active employee account is associated with this Keycloak identity"));
    }

    private static <T> ApiResponse<T> response(String message, T data) {
        return new ApiResponse<>(true, message, data, Instant.now().toString(), UUID.randomUUID().toString());
    }
}
