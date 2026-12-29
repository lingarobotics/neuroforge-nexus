package com.neuroforge.nexus.cicd.api;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.cicd.api.CicdModels.AssociateImageRepoRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.AssociateSonarProjectRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.ContainerImageDto;
import com.neuroforge.nexus.cicd.api.CicdModels.ContainerImageRepoDto;
import com.neuroforge.nexus.cicd.api.CicdModels.DeploymentApprovalDecisionRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.DeploymentApprovalDto;
import com.neuroforge.nexus.cicd.api.CicdModels.DeploymentDto;
import com.neuroforge.nexus.cicd.api.CicdModels.EnvironmentDto;
import com.neuroforge.nexus.cicd.api.CicdModels.InitiateDeploymentRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.InitiateRollbackRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.RecordPublishedImageRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.RecordSonarAnalysisRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.ReleaseDto;
import com.neuroforge.nexus.cicd.api.CicdModels.RollbackDto;
import com.neuroforge.nexus.cicd.api.CicdModels.SonarAnalysisDto;
import com.neuroforge.nexus.cicd.api.CicdModels.SonarAssociationDto;
import com.neuroforge.nexus.cicd.api.CicdModels.UpdateEnvironmentRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.VerifyDeploymentRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.VerifyRollbackRequest;
import com.neuroforge.nexus.cicd.integration.docker.ContainerArtifactService;
import com.neuroforge.nexus.cicd.integration.sonarqube.SonarQubeService;
import com.neuroforge.nexus.cicd.service.DeploymentAndReleaseService;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/cicd")
public class CicdQualityAndArtifactController {
    private final SonarQubeService sonarService;
    private final ContainerArtifactService containerService;
    private final DeploymentAndReleaseService deploymentService;
    private final AccessService access;

    public CicdQualityAndArtifactController(
            SonarQubeService sonarService,
            ContainerArtifactService containerService,
            DeploymentAndReleaseService deploymentService,
            AccessService access) {
        this.sonarService = sonarService;
        this.containerService = containerService;
        this.deploymentService = deploymentService;
        this.access = access;
    }

    // --- SonarQube ---

    @GetMapping("/sonarqube/connections/{connectionId}/projects")
    public ApiResponse<List<Map<String, Object>>> discoverSonarProjects(
            Authentication authentication,
            @PathVariable Long connectionId) {
        UserAccount actor = activeUser(authentication);
        return response("SonarQube projects", sonarService.discoverProjects(actor, connectionId));
    }

    @GetMapping("/projects/{projectId}/sonarqube/associations")
    public ApiResponse<List<SonarAssociationDto>> listSonarAssociations(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("SonarQube project associations",
                sonarService.listAssociations(actor, projectId).stream().map(SonarAssociationDto::from).toList());
    }

    @PostMapping("/projects/{projectId}/sonarqube/associations")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<SonarAssociationDto> associateSonarProject(
            Authentication authentication,
            @PathVariable Long projectId,
            @Valid @RequestBody AssociateSonarProjectRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("SonarQube project associated",
                SonarAssociationDto.from(sonarService.associateProject(
                        actor, request.connectionId(), projectId, request.repositoryIntegrationId(),
                        request.sonarProjectKey(), request.sonarProjectName(), request.discoveryMode())));
    }

    @GetMapping("/projects/{projectId}/sonarqube/analyses")
    public ApiResponse<List<SonarAnalysisDto>> listSonarAnalyses(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("SonarQube analyses",
                sonarService.listAnalysesByProject(actor, projectId).stream().map(SonarAnalysisDto::from).toList());
    }

    @PostMapping("/sonarqube/analyses")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<SonarAnalysisDto> recordSonarAnalysis(
            Authentication authentication,
            @Valid @RequestBody RecordSonarAnalysisRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("SonarQube analysis recorded",
                SonarAnalysisDto.from(sonarService.recordAnalysis(
                        actor, request.associationId(), request.buildAttemptId(), request.ceTaskId())));
    }

    @PostMapping("/sonarqube/analyses/{analysisId}/refresh")
    public ApiResponse<SonarAnalysisDto> refreshSonarAnalysis(
            Authentication authentication,
            @PathVariable Long analysisId) {
        UserAccount actor = activeUser(authentication);
        return response("SonarQube analysis refreshed",
                SonarAnalysisDto.from(sonarService.refreshAnalysis(actor, analysisId)));
    }

    // --- Docker / OCI Container Artifacts ---

    @GetMapping("/docker/connections/{connectionId}/repositories")
    public ApiResponse<List<String>> discoverRegistryRepos(
            Authentication authentication,
            @PathVariable Long connectionId) {
        UserAccount actor = activeUser(authentication);
        return response("Registry repositories", containerService.discoverRegistryRepositories(actor, connectionId));
    }

    @GetMapping("/projects/{projectId}/docker/repositories")
    public ApiResponse<List<ContainerImageRepoDto>> listImageRepositories(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("Container image repositories",
                containerService.listImageRepositories(actor, projectId).stream()
                        .map(ContainerImageRepoDto::from).toList());
    }

    @PostMapping("/projects/{projectId}/docker/repositories")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ContainerImageRepoDto> associateImageRepository(
            Authentication authentication,
            @PathVariable Long projectId,
            @Valid @RequestBody AssociateImageRepoRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Container image repository associated",
                ContainerImageRepoDto.from(containerService.associateRepository(
                        actor, request.registryConnectionId(), projectId,
                        request.repositoryIntegrationId(), request.imageRepository(), request.discoveryMode())));
    }

    @GetMapping("/projects/{projectId}/docker/publications")
    public ApiResponse<List<ContainerArtifactService.Publication>> publications(
            Authentication authentication, @PathVariable Long projectId) {
        return response("Publication history", containerService.publications(activeUser(authentication), projectId));
    }

    @GetMapping("/projects/{projectId}/docker/images")
    public ApiResponse<List<ContainerImageDto>> listImages(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("Container images",
                containerService.listImagesByProject(actor, projectId).stream()
                        .map(ContainerImageDto::from).toList());
    }

    @PostMapping("/docker/repositories/{imageRepositoryId}/discover")
    public ApiResponse<List<ContainerImageDto>> discoverImages(
            Authentication authentication,
            @PathVariable Long imageRepositoryId) {
        UserAccount actor = activeUser(authentication);
        return response("Discovered container images",
                containerService.discoverImagesFromRegistry(actor, imageRepositoryId).stream()
                        .map(ContainerImageDto::from).toList());
    }

    @PostMapping("/docker/repositories/{imageRepositoryId}/images")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ContainerImageDto> recordPublishedImage(
            Authentication authentication,
            @PathVariable Long imageRepositoryId,
            @Valid @RequestBody RecordPublishedImageRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Container image recorded",
                ContainerImageDto.from(containerService.recordPublishedImage(
                        actor, imageRepositoryId, request.buildAttemptId(),
                        request.digest(), request.tag(), request.mediaType(),
                        request.sizeBytes(), request.os(), request.architecture(),
                        request.labels(), request.verifyWithRegistry())));
    }

    // --- Environments, Deployments, Approvals, Releases & Rollbacks ---

    @GetMapping("/projects/{projectId}/environments")
    public ApiResponse<List<EnvironmentDto>> listEnvironments(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("Project environments",
                deploymentService.ensureAndListEnvironments(actor, projectId).stream()
                        .map(EnvironmentDto::from).toList());
    }

    @PatchMapping("/environments/{environmentId}")
    public ApiResponse<EnvironmentDto> updateEnvironment(
            Authentication authentication,
            @PathVariable Long environmentId,
            @RequestBody UpdateEnvironmentRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Environment policy updated",
                EnvironmentDto.from(deploymentService.updateEnvironmentPolicy(
                        actor, environmentId, request.deploymentTargetUrl(),
                        request.deploymentMechanism(), request.requiresApproval(),
                        request.requiresProviderProtection(), request.enforceQualityGate())));
    }

    @GetMapping("/projects/{projectId}/deployments")
    public ApiResponse<List<DeploymentDto>> listDeployments(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("Project deployments",
                deploymentService.listDeployments(actor, projectId).stream()
                        .map(DeploymentDto::from).toList());
    }

    @PostMapping("/deployments")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<DeploymentDto> initiateDeployment(
            Authentication authentication,
            @Valid @RequestBody InitiateDeploymentRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Deployment initiated",
                DeploymentDto.from(deploymentService.initiateDeployment(
                        actor, request.environmentId(), request.buildAttemptId(),
                        request.containerImageId(), request.versionLabel())));
    }

    @GetMapping("/deployments/{deploymentId}/approvals")
    public ApiResponse<List<DeploymentApprovalDto>> listApprovals(
            Authentication authentication,
            @PathVariable Long deploymentId) {
        UserAccount actor = activeUser(authentication);
        return response("Deployment approvals",
                deploymentService.listApprovals(actor, deploymentId).stream()
                        .map(DeploymentApprovalDto::from).toList());
    }

    @PostMapping("/deployments/{deploymentId}/approval-decision")
    public ApiResponse<DeploymentDto> decideApproval(
            Authentication authentication,
            @PathVariable Long deploymentId,
            @RequestBody DeploymentApprovalDecisionRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Deployment approval decision recorded",
                DeploymentDto.from(deploymentService.decideApproval(
                        actor, deploymentId, request.approved(),
                        request.providerProtectionVerified(), request.comment())));
    }

    @PostMapping("/deployments/{deploymentId}/verify")
    public ApiResponse<Map<String, Object>> verifyDeployment(
            Authentication authentication,
            @PathVariable Long deploymentId,
            @RequestBody VerifyDeploymentRequest request) {
        UserAccount actor = activeUser(authentication);
        var result = deploymentService.verifyAndRecordOutcome(
                actor, deploymentId, request.executionSucceeded(),
                request.reportedDeployedDigest(), request.providerExecutionId(),
                request.providerExecutionUrl(), request.failureReason(), request.releaseNotes());
        return response("Deployment outcome verified", Map.of(
                "deployment", DeploymentDto.from(result.deployment()),
                "release", result.release() == null ? Map.of() : ReleaseDto.from(result.release())
        ));
    }

    @GetMapping("/projects/{projectId}/releases")
    public ApiResponse<List<ReleaseDto>> listReleases(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("Project releases",
                deploymentService.listReleases(actor, projectId).stream().map(ReleaseDto::from).toList());
    }

    @GetMapping("/projects/{projectId}/rollbacks")
    public ApiResponse<List<RollbackDto>> listRollbacks(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("Project rollbacks",
                deploymentService.listRollbacks(actor, projectId).stream().map(RollbackDto::from).toList());
    }

    @PostMapping("/rollbacks")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<RollbackDto> initiateRollback(
            Authentication authentication,
            @Valid @RequestBody InitiateRollbackRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Rollback initiated",
                RollbackDto.from(deploymentService.initiateRollback(
                        actor, request.failedDeploymentId(), request.targetReleaseId(), request.reason())));
    }

    @PostMapping("/rollbacks/{rollbackId}/verify")
    public ApiResponse<RollbackDto> verifyRollback(
            Authentication authentication,
            @PathVariable Long rollbackId,
            @RequestBody VerifyRollbackRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Rollback verified",
                RollbackDto.from(deploymentService.verifyRollback(
                        actor, rollbackId, request.restorationSucceeded(),
                        request.verifiedRestoredDigest(), request.providerExecutionId(),
                        request.failureReason())));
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
