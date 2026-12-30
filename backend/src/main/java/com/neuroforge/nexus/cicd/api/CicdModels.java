package com.neuroforge.nexus.cicd.api;

import com.neuroforge.nexus.cicd.domain.CicdBuild;
import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdDeployment;
import com.neuroforge.nexus.cicd.domain.CicdEnums.AnalysisLifecycleStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.AssociationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DeploymentMechanism;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DeploymentStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DiscoveryMode;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DispatchStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.EnvironmentName;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import com.neuroforge.nexus.cicd.domain.CicdEnums.GitHubInstallationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.HealthStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ImageAvailabilityStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.PipelineApprovalStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGatePolicy;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGateStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ReleaseStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RollbackStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.StageStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnvironment;
import com.neuroforge.nexus.cicd.domain.CicdPipelineStage;
import com.neuroforge.nexus.cicd.domain.CicdRelease;
import com.neuroforge.nexus.cicd.domain.CicdRollback;
import com.neuroforge.nexus.cicd.domain.ContainerImage;
import com.neuroforge.nexus.cicd.domain.ContainerImageRepository;
import com.neuroforge.nexus.cicd.domain.DeploymentApproval;
import com.neuroforge.nexus.cicd.domain.GitHubAppInstallation;
import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import com.neuroforge.nexus.cicd.domain.PipelineRevision;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.domain.SonarQubeAnalysis;
import com.neuroforge.nexus.cicd.domain.SonarQubeProjectAssociation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.hibernate.proxy.HibernateProxy;

/**
 * Request and Response DTOs for Milestone 3 CI/CD APIs.
 * Never includes raw provider credentials, private keys, or webhook secrets.
 */
public final class CicdModels {
    private CicdModels() {
    }

    public record RegisterConnectionRequest(
            @NotBlank @Size(max = 150) String name,
            @NotNull ProviderType providerType,
            @NotBlank @Size(max = 500) String baseUrl,
            @NotBlank @Size(max = 40) String authType,
            String usernameOrAppId,
            String secretCredential,
            String webhookSecret,
            boolean privateHost) {
        @Override
        public String toString() {
            return "RegisterConnectionRequest[name=" + name + ", providerType=" + providerType + ", secret=[REDACTED]]";
        }
    }

    public record RotateConnectionSecretRequest(String secretCredential, String webhookSecret) {
        @Override
        public String toString() {
            return "RotateConnectionSecretRequest[secret=[REDACTED]]";
        }
    }

    public record UpdateConnectionRequest(
            @Size(max = 150) String name,
            @Size(max = 500) String baseUrl,
            @Size(max = 40) String authType,
            String usernameOrAppId,
            Boolean privateHost) {
    }

    public record TestConnectionRequest(
            @NotNull ProviderType providerType,
            @NotBlank @Size(max = 500) String baseUrl,
            @NotBlank @Size(max = 40) String authType,
            String usernameOrAppId,
            String secretCredential,
            boolean privateHost) {
        @Override
        public String toString() {
            return "TestConnectionRequest[providerType=" + providerType + ", baseUrl=" + baseUrl + ", secret=[REDACTED]]";
        }
    }

    public record TestConnectionResult(
            boolean healthy,
            String message) {
    }

    public record ProviderConnectionDto(
            Long id,
            String name,
            ProviderType providerType,
            String baseUrl,
            String authType,
            String usernameOrAppId,
            boolean privateHost,
            boolean hostApproved,
            ConnectionStatus status,
            HealthStatus lastHealthStatus,
            LocalDateTime lastHealthCheckedAt,
            String lastHealthMessage,
            LocalDateTime credentialRotatedAt,
            LocalDateTime createdAt) {
        public static ProviderConnectionDto from(ProviderConnection c) {
            return new ProviderConnectionDto(
                    c.id, c.name, c.providerType, c.baseUrl, c.authType, c.usernameOrAppId,
                    c.privateHost, c.hostApproved, c.status, c.lastHealthStatus,
                    c.lastHealthCheckedAt, c.lastHealthMessage, c.credentialRotatedAt, c.createdAt);
        }
    }

    public record GitHubInstallationDto(
            Long id,
            Long connectionId,
            Long installationId,
            String accountLogin,
            String accountType,
            String repositorySelection,
            GitHubInstallationStatus lifecycleStatus,
            String initiatedByUserId,
            String approvedByUserId,
            LocalDateTime approvedAt,
            LocalDateTime createdAt) {
        public static GitHubInstallationDto from(GitHubAppInstallation g) {
            return new GitHubInstallationDto(
                    g.id, g.connection.id, g.installationId, g.accountLogin, g.accountType,
                    g.repositorySelection, g.lifecycleStatus,
                    g.initiatedBy.userId,
                    g.approvedBy == null ? null : g.approvedBy.userId,
                    g.approvedAt, g.createdAt);
        }
    }

    public record GitHubCallbackRequest(
            @NotBlank String stateToken,
            @NotNull Long installationId,
            String setupAction) {
    }

    public record RegisterRepositoryRequest(
            Long githubInstallationId,
            @NotBlank String externalRepoId,
            @NotBlank String ownerName,
            @NotBlank String repoName,
            @NotBlank String htmlUrl,
            String defaultBranch,
            @NotBlank String responsibleEmployeeUserId,
            String adminSupervisorUserId,
            List<String> contributorUserIds) {
    }

    public record RepositoryIntegrationDto(
            Long id,
            Long projectId,
            RepositoryProviderType providerType,
            Long githubInstallationId,
            String externalRepoId,
            String ownerName,
            String repoName,
            String fullName,
            String htmlUrl,
            String defaultBranch,
            RepositoryStatus status,
            String registeredByUserId,
            String responsibleEmployeeUserId,
            String pmOwnerUserId,
            LocalDateTime lastReconciledAt) {
        public static RepositoryIntegrationDto from(RepositoryIntegration r) {
            return new RepositoryIntegrationDto(
                    r.id, r.project.id, r.providerType,
                    r.githubInstallation == null ? null : r.githubInstallation.id,
                    r.externalRepoId, r.ownerName, r.repoName, r.fullName, r.htmlUrl,
                    r.defaultBranch, r.status, r.registeredBy.userId,
                    r.responsibleEmployee.userId, r.pmOwner.userId, r.lastReconciledAt);
        }
    }

    public record CreatePipelineRequest(
            @NotNull Long repositoryIntegrationId,
            @NotBlank @Size(max = 200) String name,
            @NotNull ExecutionProvider executionProvider,
            Long providerConnectionId,
            @NotBlank @Size(max = 500) String workflowOrJobIdentifier,
            DiscoveryMode discoveryMode,
            @NotBlank @Size(max = 255) String branch,
            String folderPath,
            Map<String, Object> inputSchema,
            Map<String, Object> defaultParameters,
            QualityGatePolicy qualityGatePolicy,
            Long sonarqubeAssociationId,
            Long imageRepositoryId) {
    }

    public record UpdatePipelineRequest(
            String branch,
            String workflowOrJobIdentifier,
            String folderPath,
            Map<String, Object> inputSchema,
            Map<String, Object> defaultParameters,
            QualityGatePolicy qualityGatePolicy,
            Long sonarqubeAssociationId,
            Long imageRepositoryId,
            String changeSummary) {
    }

    public record PipelineDto(
            Long id,
            Long projectId,
            Long repositoryIntegrationId,
            String repositoryFullName,
            String name,
            ExecutionProvider executionProvider,
            Long providerConnectionId,
            String workflowOrJobIdentifier,
            DiscoveryMode discoveryMode,
            String branch,
            String folderPath,
            Map<String, Object> inputSchema,
            Map<String, Object> defaultParameters,
            QualityGatePolicy qualityGatePolicy,
            Long sonarqubeAssociationId,
            Long imageRepositoryId,
            Integer revisionNumber,
            PipelineApprovalStatus approvalStatus,
            boolean enabled,
            String configuredByUserId,
            String approvedByUserId,
            LocalDateTime approvedAt) {
        public static PipelineDto from(PipelineConfiguration p) {
            return new PipelineDto(
                    p.id, p.project.id, p.repositoryIntegration.id, p.repositoryIntegration.fullName,
                    p.name, p.executionProvider,
                    p.providerConnection == null ? null : p.providerConnection.id,
                    p.workflowOrJobIdentifier, p.discoveryMode, p.branch, p.folderPath,
                    p.inputSchema, p.defaultParameters, p.qualityGatePolicy,
                    p.sonarqubeAssociation == null ? null : associationId(p.sonarqubeAssociation, p.sonarqubeAssociation.id),
                    p.imageRepository == null ? null : associationId(p.imageRepository, p.imageRepository.id),
                    p.revisionNumber, p.approvalStatus, p.enabled,
                    p.configuredBy.userId,
                    p.approvedBy == null ? null : p.approvedBy.userId,
                    p.approvedAt);
        }

        // Direct field access on a detached Hibernate proxy would return null even for its ID.
        private static Long associationId(Object association, Long fieldId) {
            return association instanceof HibernateProxy proxy
                    ? (Long) proxy.getHibernateLazyInitializer().getInternalIdentifier()
                    : fieldId;
        }
    }

    public record PipelineRevisionDto(
            Long id,
            Integer revisionNumber,
            String branch,
            String workflowOrJobIdentifier,
            QualityGatePolicy qualityGatePolicy,
            PipelineApprovalStatus approvalStatus,
            String changedByUserId,
            String changeSummary,
            LocalDateTime createdAt) {
        public static PipelineRevisionDto from(PipelineRevision r) {
            return new PipelineRevisionDto(
                    r.id, r.revisionNumber, r.branch, r.workflowOrJobIdentifier,
                    r.qualityGatePolicy, r.approvalStatus, r.changedBy.userId,
                    r.changeSummary, r.createdAt);
        }
    }

    public record TriggerBuildRequest(String branchOverride, Map<String, Object> inputParameters) {
    }

    public record RecoverAttemptRequest(@NotNull BuildStatus resolvedStatus, @NotBlank String resolutionNote) {
    }

    public record BuildDto(
            Long id,
            Long projectId,
            Long pipelineId,
            String pipelineName,
            ExecutionProvider executionProvider,
            Integer buildNumber,
            String branch,
            String commitSha,
            BuildStatus status,
            String triggeredByUserId,
            Long latestAttemptId,
            LocalDateTime createdAt) {
        public static BuildDto from(CicdBuild b) {
            return new BuildDto(
                    b.id, b.project.id, b.pipeline.id, b.pipeline.name, b.pipeline.executionProvider,
                    b.buildNumber, b.branch, b.commitSha, b.status, b.triggeredBy.userId,
                    b.latestAttemptId, b.createdAt);
        }
    }

    public record BuildAttemptDto(
            Long id,
            Long buildId,
            Long pipelineId,
            Integer attemptNumber,
            String correlationUuid,
            ExecutionProvider executionProvider,
            Long githubRunId,
            Integer githubRunAttempt,
            Long jenkinsQueueId,
            Integer jenkinsBuildNumber,
            String providerExecutionUrl,
            DispatchStatus dispatchStatus,
            BuildStatus status,
            String failureReason,
            LocalDateTime startedAt,
            LocalDateTime completedAt,
            Long durationSeconds,
            String triggeredByUserId,
            String recoveredByUserId,
            LocalDateTime lastReconciledAt) {
        public static BuildAttemptDto from(CicdBuildAttempt a) {
            return new BuildAttemptDto(
                    a.id, a.build.id, a.pipeline.id, a.attemptNumber, a.correlationUuid,
                    a.executionProvider, a.githubRunId, a.githubRunAttempt,
                    a.jenkinsQueueId, a.jenkinsBuildNumber, a.providerExecutionUrl,
                    a.dispatchStatus, a.status, a.failureReason, a.startedAt,
                    a.completedAt, a.durationSeconds, a.triggeredBy.userId,
                    a.recoveredBy == null ? null : a.recoveredBy.userId,
                    a.lastReconciledAt);
        }
    }

    public record PipelineStageDto(
            Long id, String stageName, Integer stageOrder, StageStatus status,
            LocalDateTime startedAt, LocalDateTime completedAt, Long durationSeconds, String errorMessage) {
        public static PipelineStageDto from(CicdPipelineStage s) {
            return new PipelineStageDto(
                    s.id, s.stageName, s.stageOrder, s.status, s.startedAt,
                    s.completedAt, s.durationSeconds, s.errorMessage);
        }
    }

    public record AssociateSonarProjectRequest(
            @NotNull Long connectionId,
            @NotNull Long repositoryIntegrationId,
            @NotBlank String sonarProjectKey,
            @NotBlank String sonarProjectName,
            DiscoveryMode discoveryMode) {
    }

    public record SonarAssociationDto(
            Long id, Long connectionId, Long projectId, Long repositoryIntegrationId,
            String sonarProjectKey, String sonarProjectName, DiscoveryMode discoveryMode, AssociationStatus status) {
        public static SonarAssociationDto from(SonarQubeProjectAssociation a) {
            return new SonarAssociationDto(
                    a.id, a.connection.id, a.project.id, a.repositoryIntegration.id,
                    a.sonarProjectKey, a.sonarProjectName, a.discoveryMode, a.status);
        }
    }

    public record RecordSonarAnalysisRequest(@NotNull Long associationId, @NotNull Long buildAttemptId, String ceTaskId) {
    }

    public record SonarAnalysisDto(
            Long id, Long associationId, String sonarProjectKey, Long buildAttemptId, String triggerSource, Long codeAnalysisRunId,
            String ceTaskId, String analysisId, AnalysisLifecycleStatus lifecycleStatus,
            QualityGateStatus qualityGateStatus, Integer bugs, Integer vulnerabilities,
            Integer codeSmells, BigDecimal coverage, BigDecimal duplicatedLinesDensity,
            String maintainabilityRating, String errorMessage, LocalDateTime analyzedAt) {
        public static SonarAnalysisDto from(SonarQubeAnalysis s) {
            var mapping = org.hibernate.Hibernate.unproxy(s.association, SonarQubeProjectAssociation.class);
            return new SonarAnalysisDto(
                    s.id, mapping.id, mapping.sonarProjectKey,
                    s.buildAttempt == null ? null : s.buildAttempt.id, s.triggerSource,
                    s.codeAnalysisRun == null ? null : s.codeAnalysisRun.id,
                    s.ceTaskId, s.analysisId, s.lifecycleStatus, s.qualityGateStatus,
                    s.bugs, s.vulnerabilities, s.codeSmells, s.coverage,
                    s.duplicatedLinesDensity, s.maintainabilityRating, s.errorMessage, s.analyzedAt);
        }
    }

    public record AssociateImageRepoRequest(
            @NotNull Long registryConnectionId,
            Long repositoryIntegrationId,
            @NotBlank String imageRepository,
            DiscoveryMode discoveryMode) {
    }

    public record ContainerImageRepoDto(
            Long id, Long registryConnectionId, Long projectId, Long repositoryIntegrationId,
            String imageRepository, DiscoveryMode discoveryMode, AssociationStatus status) {
        public static ContainerImageRepoDto from(ContainerImageRepository r) {
            return new ContainerImageRepoDto(
                    r.id, r.registryConnection.id, r.project.id,
                    r.repositoryIntegration == null ? null : r.repositoryIntegration.id,
                    r.imageRepository, r.discoveryMode, r.status);
        }
    }

    public record RecordPublishedImageRequest(
            Long buildAttemptId,
            @NotBlank String digest,
            String tag,
            String mediaType,
            Long sizeBytes,
            String os,
            String architecture,
            Map<String, Object> labels,
            boolean verifyWithRegistry) {
    }

    public record ContainerImageDto(
            Long id, Long imageRepositoryId, String imageRepository, Long buildAttemptId,
            Long pipelineId, Long projectId, String digest, String tag, String mediaType,
            Long sizeBytes, String os, String architecture, boolean digestVerified,
            ImageAvailabilityStatus availabilityStatus, LocalDateTime publishedAt, LocalDateTime discoveredAt) {
        public static ContainerImageDto from(ContainerImage c) {
            var repo = org.hibernate.Hibernate.unproxy(c.imageRepository, ContainerImageRepository.class);
            return new ContainerImageDto(
                    c.id, repo.id, repo.imageRepository,
                    c.buildAttempt == null ? null : c.buildAttempt.id,
                    c.pipeline == null ? null : c.pipeline.id,
                    c.project.id, c.digest, c.tag, c.mediaType, c.sizeBytes,
                    c.os, c.architecture, c.digestVerified && c.manifestVerifiedAt != null, c.availabilityStatus,
                    c.publishedAt, c.discoveredAt);
        }
    }

    public record UpdateEnvironmentRequest(
            String deploymentTargetUrl,
            DeploymentMechanism deploymentMechanism,
            Boolean requiresApproval,
            Boolean requiresProviderProtection,
            Boolean enforceQualityGate) {
    }

    public record EnvironmentDto(
            Long id, Long projectId, EnvironmentName name, String deploymentTargetUrl,
            DeploymentMechanism deploymentMechanism, boolean requiresApproval,
            boolean requiresProviderProtection, boolean enforceQualityGate, boolean active) {
        public static EnvironmentDto from(CicdEnvironment e) {
            return new EnvironmentDto(
                    e.id, e.project.id, e.name, e.deploymentTargetUrl, e.deploymentMechanism,
                    e.requiresApproval, e.requiresProviderProtection, e.enforceQualityGate, e.active);
        }
    }

    public record InitiateDeploymentRequest(
            @NotNull Long environmentId,
            @NotNull Long buildAttemptId,
            Long containerImageId,
            @NotBlank String versionLabel) {
    }

    public record DeploymentApprovalDecisionRequest(
            boolean approved,
            boolean providerProtectionVerified,
            String comment) {
    }

    public record VerifyDeploymentRequest(
            boolean executionSucceeded,
            String reportedDeployedDigest,
            String providerExecutionId,
            String providerExecutionUrl,
            String failureReason,
            String releaseNotes) {
    }

    public record DeploymentDto(
            Long id, Long projectId, Long environmentId, EnvironmentName environmentName,
            Long pipelineId, Long buildAttemptId, Long containerImageId,
            String intendedDigest, String reportedDeployedDigest, boolean digestVerified,
            String versionLabel, DeploymentStatus status, String providerExecutionId,
            String providerExecutionUrl, String failureReason, String initiatedByUserId,
            LocalDateTime deployedAt, LocalDateTime createdAt) {
        public static DeploymentDto from(CicdDeployment d) {
            return new DeploymentDto(
                    d.id, d.project.id, d.environment.id, d.environment.name,
                    d.pipeline.id, d.buildAttempt.id,
                    d.containerImage == null ? null : d.containerImage.id,
                    d.intendedDigest, d.reportedDeployedDigest, d.digestVerified,
                    d.versionLabel, d.status, d.providerExecutionId, d.providerExecutionUrl,
                    d.failureReason, d.initiatedBy.userId, d.deployedAt, d.createdAt);
        }
    }

    public record DeploymentApprovalDto(
            Long id, Long deploymentId, String approverUserId,
            String decision, boolean providerProtectionVerified, String comment,
            LocalDateTime expiresAt, LocalDateTime decidedAt) {
        public static DeploymentApprovalDto from(DeploymentApproval a) {
            return new DeploymentApprovalDto(
                    a.id, a.deployment.id,
                    a.approver == null ? null : a.approver.userId,
                    a.decision.name(), a.providerProtectionVerified, a.comment,
                    a.expiresAt, a.decidedAt);
        }
    }

    public record ReleaseDto(
            Long id, Long projectId, Long pipelineId, Long buildId, Long buildAttemptId,
            Long sonarqubeAnalysisId, Long containerImageId, String imageDigest,
            Long deploymentId, String version, String releaseNotes,
            ReleaseStatus status, String releasedByUserId, LocalDateTime releasedAt) {
        public static ReleaseDto from(CicdRelease r) {
            return new ReleaseDto(
                    r.id, r.project.id, r.pipeline.id, r.build.id, r.buildAttempt.id,
                    r.sonarqubeAnalysis == null ? null : r.sonarqubeAnalysis.id,
                    r.containerImage == null ? null : r.containerImage.id,
                    r.containerImage == null ? null : r.containerImage.digest,
                    r.deployment.id, r.version, r.releaseNotes, r.status,
                    r.releasedBy.userId, r.releasedAt);
        }
    }

    public record InitiateRollbackRequest(
            @NotNull Long failedDeploymentId,
            @NotNull Long targetReleaseId,
            @NotBlank String reason) {
    }

    public record VerifyRollbackRequest(
            boolean restorationSucceeded,
            String verifiedRestoredDigest,
            String providerExecutionId,
            String failureReason) {
    }

    public record RollbackDto(
            Long id, Long projectId, Long environmentId, Long failedDeploymentId,
            Long targetReleaseId, Long targetDeploymentId, String targetDigest,
            String verifiedRestoredDigest, boolean digestVerified, RollbackStatus status,
            String reason, String failureReason, String initiatedByUserId,
            LocalDateTime completedAt, LocalDateTime createdAt) {
        public static RollbackDto from(CicdRollback r) {
            return new RollbackDto(
                    r.id, r.project.id, r.environment.id, r.failedDeployment.id,
                    r.targetRelease.id, r.targetDeployment.id, r.targetDigest,
                    r.verifiedRestoredDigest, r.digestVerified, r.status,
                    r.reason, r.failureReason, r.initiatedBy.userId,
                    r.completedAt, r.createdAt);
        }
    }
}
