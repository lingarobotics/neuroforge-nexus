package com.neuroforge.nexus.cicd.service;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdDeployment;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ApprovalDecision;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DeploymentMechanism;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DeploymentStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.EnvironmentName;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ReleaseStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RollbackStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnvironment;
import com.neuroforge.nexus.cicd.domain.CicdRelease;
import com.neuroforge.nexus.cicd.domain.CicdRollback;
import com.neuroforge.nexus.cicd.domain.ContainerImage;
import com.neuroforge.nexus.cicd.domain.DeploymentApproval;
import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import com.neuroforge.nexus.cicd.domain.SonarQubeAnalysis;
import com.neuroforge.nexus.cicd.integration.sonarqube.SonarQubeService;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import com.neuroforge.nexus.cicd.repository.CicdDeploymentRepository;
import com.neuroforge.nexus.cicd.repository.CicdEnvironmentRepository;
import com.neuroforge.nexus.cicd.repository.CicdReleaseRepository;
import com.neuroforge.nexus.cicd.repository.CicdRollbackRepository;
import com.neuroforge.nexus.cicd.repository.ContainerImageRepositoryJpa;
import com.neuroforge.nexus.cicd.repository.DeploymentApprovalRepository;
import com.neuroforge.nexus.cicd.repository.SonarQubeAnalysisRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Manages project-scoped environments, deployment policies, two-layer production approvals,
 * immutable OCI digest verification, release history, and verified artifact rollbacks.
 */
@Service
public class DeploymentAndReleaseService {
    private void requireVerifiedPublication(CicdBuildAttempt attempt, ContainerImage image) {
        var repo = org.hibernate.Hibernate.unproxy(attempt.pipeline.imageRepository,
                com.neuroforge.nexus.cicd.domain.ContainerImageRepository.class);
        if (repo == null || !org.hibernate.Hibernate.unproxy(image.imageRepository,
                com.neuroforge.nexus.cicd.domain.ContainerImageRepository.class).id.equals(repo.id) || !image.digestVerified
                || image.manifestVerifiedAt == null || !"AVAILABLE".equals(image.availabilityStatus.name())
                || !"ACTIVE".equals(repo.registryConnection.status.name()) || !"ACTIVE".equals(repo.status.name())
                || !publications.existsByAttemptIdAndRepositoryIdAndImageIdAndDigestAndState(
                        attempt.id, repo.id, image.id, image.digest, "VERIFIED")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Verified publication for this attempt is required");
        }
    }

    private final CicdEnvironmentRepository environments;
    private final CicdDeploymentRepository deployments;
    private final DeploymentApprovalRepository approvals;
    private final CicdReleaseRepository releases;
    private final CicdRollbackRepository rollbacks;
    private final CicdBuildAttemptRepository attempts;
    private final ContainerImageRepositoryJpa images;
    private final SonarQubeAnalysisRepository sonarAnalyses;
    private final SonarQubeService sonarService;
    private final CicdAccessService access;
    private final CicdAuditService audit;
    private final CicdProperties properties;
    private final com.neuroforge.nexus.cicd.repository.CicdPublicationRepository publications;

    public DeploymentAndReleaseService(
            CicdEnvironmentRepository environments,
            CicdDeploymentRepository deployments,
            DeploymentApprovalRepository approvals,
            CicdReleaseRepository releases,
            CicdRollbackRepository rollbacks,
            CicdBuildAttemptRepository attempts,
            ContainerImageRepositoryJpa images,
            SonarQubeAnalysisRepository sonarAnalyses,
            SonarQubeService sonarService,
            CicdAccessService access,
            CicdAuditService audit,
            CicdProperties properties,
            com.neuroforge.nexus.cicd.repository.CicdPublicationRepository publications) {
        this.publications = publications;
        this.environments = environments;
        this.deployments = deployments;
        this.approvals = approvals;
        this.releases = releases;
        this.rollbacks = rollbacks;
        this.attempts = attempts;
        this.images = images;
        this.sonarAnalyses = sonarAnalyses;
        this.sonarService = sonarService;
        this.access = access;
        this.audit = audit;
        this.properties = properties;
    }

    @Transactional
    public List<CicdEnvironment> ensureAndListEnvironments(UserAccount actor, Long projectId) {
        Project project = access.requireProjectAccess(actor, projectId);
        List<CicdEnvironment> existing = environments.findAllByProjectIdOrderByIdAsc(projectId);
        if (existing.isEmpty()) {
            for (EnvironmentName envName : EnvironmentName.values()) {
                CicdEnvironment env = new CicdEnvironment();
                env.project = project;
                env.name = envName;
                env.deploymentMechanism = DeploymentMechanism.PIPELINE_DISPATCH;
                env.requiresApproval = envName == EnvironmentName.PRODUCTION || envName == EnvironmentName.STAGING;
                env.requiresProviderProtection = envName == EnvironmentName.PRODUCTION;
                env.enforceQualityGate = true;
                env.active = true;
                environments.save(env);
            }
            existing = environments.findAllByProjectIdOrderByIdAsc(projectId);
        }
        return existing;
    }

    @Transactional
    public CicdEnvironment updateEnvironmentPolicy(
            UserAccount actor,
            Long environmentId,
            String deploymentTargetUrl,
            DeploymentMechanism mechanism,
            Boolean requiresApproval,
            Boolean requiresProviderProtection,
            Boolean enforceQualityGate) {
        CicdEnvironment env = environments.findById(environmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Environment not found"));
        access.requirePipelineConfigAuthority(actor, env.project.id);

        if (deploymentTargetUrl != null) {
            env.deploymentTargetUrl = deploymentTargetUrl.isBlank() ? null : deploymentTargetUrl.trim();
        }
        if (mechanism != null) {
            env.deploymentMechanism = mechanism;
        }
        if (requiresApproval != null) {
            if (env.name == EnvironmentName.PRODUCTION && !requiresApproval) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Production environment must always require approval");
            }
            env.requiresApproval = requiresApproval;
        }
        if (requiresProviderProtection != null) {
            if (env.name == EnvironmentName.PRODUCTION && !requiresProviderProtection) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Production environment must require provider-side deployment protection");
            }
            env.requiresProviderProtection = requiresProviderProtection;
        }
        if (enforceQualityGate != null) {
            env.enforceQualityGate = enforceQualityGate;
        }
        return environments.save(env);
    }

    @Transactional(readOnly = true)
    public List<CicdDeployment> listDeployments(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return deployments.findAllByProjectIdOrderByIdDesc(projectId);
    }

    @Transactional(readOnly = true)
    public List<DeploymentApproval> listApprovals(UserAccount actor, Long deploymentId) {
        CicdDeployment deployment = getDeploymentEntity(deploymentId);
        access.requireProjectAccess(actor, deployment.project.id);
        return approvals.findAllByDeploymentIdOrderByIdDesc(deploymentId);
    }

    @Transactional(readOnly = true)
    public List<CicdRelease> listReleases(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return releases.findAllByProjectIdOrderByReleasedAtDesc(projectId);
    }

    @Transactional(readOnly = true)
    public List<CicdRollback> listRollbacks(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return rollbacks.findAllByProjectIdOrderByCreatedAtDesc(projectId);
    }

    @Transactional
    public CicdDeployment initiateDeployment(
            UserAccount actor,
            Long environmentId,
            Long buildAttemptId,
            Long containerImageId,
            String versionLabel) {
        CicdEnvironment env = environments.findById(environmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Environment not found"));
        access.requireBuildOperationAuthority(actor, env.project.id);

        CicdBuildAttempt attempt = attempts.findById(buildAttemptId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "BuildAttempt not found"));
        if (!attempt.build.project.id.equals(env.project.id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BuildAttempt belongs to another project");
        }
        if (attempt.status != BuildStatus.SUCCEEDED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only SUCCEEDED build attempts may be deployed (current: " + attempt.status + ")");
        }
        PipelineConfiguration pipeline = attempt.pipeline;
        if (env.enforceQualityGate && !sonarService.isQualityGateSatisfied(pipeline, attempt)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Deployment blocked by pipeline SonarQube quality-gate policy");
        }

        ContainerImage image = null;
        var context = attempt.evidenceContext;
        boolean standalone = context != null && "STANDALONE".equals(context.get("origin"));
        boolean requiresImage = pipeline.imageRepository != null || (context != null && context.containsKey("registry"));
        if (standalone || BuildExecutionService.analysisOnly(pipeline) || (requiresImage && containerImageId == null)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A deployable build and its verified image are required");
        }
        String intendedDigest = null;
        if (containerImageId != null) {
            image = images.findById(containerImageId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Container image not found"));
            if (!image.project.id.equals(env.project.id)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Container image belongs to another project");
            }
            requireVerifiedPublication(attempt, image);
            intendedDigest = image.digest;
        }

        CicdDeployment deployment = new CicdDeployment();
        deployment.project = env.project;
        deployment.environment = env;
        deployment.pipeline = pipeline;
        deployment.buildAttempt = attempt;
        deployment.containerImage = image;
        deployment.intendedDigest = intendedDigest;
        deployment.versionLabel = versionLabel.trim();
        deployment.initiatedBy = actor;
        deployment.status = (env.requiresApproval || env.name == EnvironmentName.PRODUCTION)
                ? DeploymentStatus.PENDING_APPROVAL
                : DeploymentStatus.IN_PROGRESS;
        deployment = deployments.save(deployment);

        if (deployment.status == DeploymentStatus.PENDING_APPROVAL) {
            DeploymentApproval approval = new DeploymentApproval();
            approval.deployment = deployment;
            approval.decision = ApprovalDecision.PENDING;
            approval.expiresAt = LocalDateTime.now().plusHours(properties.getProductionApprovalExpiryHours());
            approvals.save(approval);
        }

        audit.record("DEPLOYMENT_INITIATED", actor, "DEPLOYMENT", deployment.id.toString(),
                Map.of("environment", env.name.name(), "status", deployment.status.name(),
                        "intendedDigest", intendedDigest == null ? "NONE" : intendedDigest));
        return deployment;
    }

    @Transactional
    public CicdDeployment decideApproval(
            UserAccount actor,
            Long deploymentId,
            boolean approved,
            boolean providerProtectionVerified,
            String comment) {
        CicdDeployment deployment = getDeploymentEntity(deploymentId);
        access.requireDeploymentApprovalAuthority(actor, deployment);

        if (deployment.status != DeploymentStatus.PENDING_APPROVAL) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Deployment is not awaiting approval (current: " + deployment.status + ")");
        }

        List<DeploymentApproval> pendingList = approvals.findAllByDeploymentIdAndDecision(
                deployment.id, ApprovalDecision.PENDING);
        if (pendingList.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No active pending approval found");
        }

        DeploymentApproval approval = pendingList.getFirst();
        if (approval.expiresAt.isBefore(LocalDateTime.now())) {
            approval.decision = ApprovalDecision.EXPIRED;
            approvals.save(approval);
            deployment.status = DeploymentStatus.CANCELLED;
            deployments.save(deployment);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Approval request has expired");
        }

        if (approved && deployment.environment.requiresProviderProtection && !providerProtectionVerified) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Production deployment requires provider-side deployment protection verification");
        }

        if (approved && deployment.containerImage != null) {
            requireVerifiedPublication(deployment.buildAttempt, deployment.containerImage);
        }
        approval.approver = actor;
        approval.decision = approved ? ApprovalDecision.APPROVED : ApprovalDecision.REJECTED;
        approval.providerProtectionVerified = providerProtectionVerified;
        approval.comment = comment;
        approval.decidedAt = LocalDateTime.now();
        approvals.save(approval);

        deployment.status = approved ? DeploymentStatus.IN_PROGRESS : DeploymentStatus.CANCELLED;
        deployment = deployments.save(deployment);

        audit.record(approved ? "DEPLOYMENT_APPROVED" : "DEPLOYMENT_REJECTED",
                actor, "DEPLOYMENT", deployment.id.toString(),
                Map.of("environment", deployment.environment.name.name(),
                        "providerProtectionVerified", providerProtectionVerified));
        return deployment;
    }

    @Transactional
    public DeploymentVerificationResult verifyAndRecordOutcome(
            UserAccount actor,
            Long deploymentId,
            boolean executionSucceeded,
            String reportedDeployedDigest,
            String providerExecutionId,
            String providerExecutionUrl,
            String failureReason,
            String releaseNotes) {
        CicdDeployment deployment = getDeploymentEntity(deploymentId);
        access.requireBuildOperationAuthority(actor, deployment.project.id);

        if (deployment.status == DeploymentStatus.PENDING_APPROVAL || deployment.status == DeploymentStatus.CANCELLED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot complete a deployment in status " + deployment.status);
        }

        deployment.providerExecutionId = providerExecutionId;
        deployment.providerExecutionUrl = providerExecutionUrl;
        deployment.reportedDeployedDigest = reportedDeployedDigest == null || reportedDeployedDigest.isBlank()
                ? null
                : reportedDeployedDigest.trim();

        if (!executionSucceeded) {
            deployment.status = DeploymentStatus.FAILED;
            deployment.failureReason = failureReason == null ? "Deployment execution failed" : failureReason;
            deployment = deployments.save(deployment);
            return new DeploymentVerificationResult(deployment, null);
        }

        if (deployment.containerImage != null) {
            requireVerifiedPublication(deployment.buildAttempt, deployment.containerImage);
        }
        if (deployment.intendedDigest != null) {
            boolean matches = deployment.reportedDeployedDigest != null
                    && deployment.intendedDigest.equals(deployment.reportedDeployedDigest);
            deployment.digestVerified = matches;
            if (!matches) {
                deployment.status = DeploymentStatus.UNVERIFIED;
                deployment.failureReason = "Deployed digest missing or mismatched against intended digest "
                        + deployment.intendedDigest;
                deployment = deployments.save(deployment);
                audit.record("DEPLOYMENT_DIGEST_MISMATCH", actor, "DEPLOYMENT", deployment.id.toString(),
                        Map.of("intended", deployment.intendedDigest,
                                "reported", String.valueOf(deployment.reportedDeployedDigest)));
                return new DeploymentVerificationResult(deployment, null);
            }
        } else {
            deployment.digestVerified = false;
        }

        deployment.status = DeploymentStatus.SUCCEEDED;
        deployment.deployedAt = LocalDateTime.now();
        deployment = deployments.save(deployment);

        CicdRelease release = createReleaseForDeployment(actor, deployment, releaseNotes);
        audit.record("DEPLOYMENT_VERIFIED_SUCCEEDED", actor, "DEPLOYMENT", deployment.id.toString(),
                Map.of("releaseId", release.id, "version", release.version));
        return new DeploymentVerificationResult(deployment, release);
    }

    @Transactional
    public CicdRollback initiateRollback(
            UserAccount actor,
            Long failedDeploymentId,
            Long targetReleaseId,
            String reason) {
        CicdDeployment failed = getDeploymentEntity(failedDeploymentId);
        access.requireBuildOperationAuthority(actor, failed.project.id);

        CicdRelease targetRelease = releases.findById(targetReleaseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Target release not found"));
        if (!targetRelease.project.id.equals(failed.project.id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Target release belongs to another project");
        }
        if (targetRelease.containerImage != null) {
            requireVerifiedPublication(targetRelease.deployment.buildAttempt, targetRelease.containerImage);
        }
        if (targetRelease.deployment.id.equals(failed.id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot roll back a deployment to itself");
        }
        String targetDigest = targetRelease.containerImage != null
                ? targetRelease.containerImage.digest
                : targetRelease.deployment.intendedDigest;

        CicdRollback rollback = new CicdRollback();
        rollback.project = failed.project;
        rollback.environment = failed.environment;
        rollback.failedDeployment = failed;
        rollback.targetRelease = targetRelease;
        rollback.targetDeployment = targetRelease.deployment;
        rollback.restoredImage = targetRelease.containerImage;
        rollback.targetDigest = targetDigest;
        rollback.status = RollbackStatus.IN_PROGRESS;
        rollback.reason = reason.trim();
        rollback.initiatedBy = actor;
        rollback.authorizedBy = actor;
        rollback = rollbacks.save(rollback);

        audit.record("ROLLBACK_INITIATED", actor, "ROLLBACK", rollback.id.toString(),
                Map.of("failedDeploymentId", failed.id, "targetReleaseId", targetRelease.id,
                        "targetDigest", targetDigest == null ? "NONE" : targetDigest));
        return rollback;
    }

    @Transactional
    public CicdRollback verifyRollback(
            UserAccount actor,
            Long rollbackId,
            boolean restorationSucceeded,
            String verifiedRestoredDigest,
            String providerExecutionId,
            String failureReason) {
        CicdRollback rollback = rollbacks.findById(rollbackId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rollback record not found"));
        access.requireBuildOperationAuthority(actor, rollback.project.id);

        rollback.providerExecutionId = providerExecutionId;
        rollback.verifiedRestoredDigest = verifiedRestoredDigest == null || verifiedRestoredDigest.isBlank()
                ? null
                : verifiedRestoredDigest.trim();

        if (!restorationSucceeded) {
            rollback.status = RollbackStatus.FAILED;
            rollback.failureReason = failureReason == null ? "Rollback execution failed" : failureReason;
            return rollbacks.save(rollback);
        }

        if (rollback.restoredImage != null) {
            requireVerifiedPublication(rollback.targetDeployment.buildAttempt, rollback.restoredImage);
        }
        if (rollback.targetDigest != null) {
            boolean matches = rollback.verifiedRestoredDigest != null
                    && rollback.targetDigest.equals(rollback.verifiedRestoredDigest);
            rollback.digestVerified = matches;
            if (!matches) {
                rollback.status = RollbackStatus.UNVERIFIED;
                rollback.failureReason = "Restored digest missing or mismatched against target digest "
                        + rollback.targetDigest;
                return rollbacks.save(rollback);
            }
        } else {
            rollback.digestVerified = false;
        }

        rollback.status = RollbackStatus.SUCCEEDED;
        rollback.completedAt = LocalDateTime.now();
        rollback = rollbacks.save(rollback);

        CicdDeployment failed = rollback.failedDeployment;
        failed.status = DeploymentStatus.ROLLED_BACK;
        deployments.save(failed);

        audit.record("ROLLBACK_VERIFIED_SUCCEEDED", actor, "ROLLBACK", rollback.id.toString(),
                Map.of("verifiedDigest", String.valueOf(rollback.verifiedRestoredDigest)));
        return rollback;
    }

    private CicdRelease createReleaseForDeployment(
            UserAccount actor, CicdDeployment deployment, String releaseNotes) {
        String version = deployment.versionLabel;
        if (releases.existsByProjectIdAndVersion(deployment.project.id, version)) {
            version = version + "-d" + deployment.id;
        }
        SonarQubeAnalysis latestSonar = sonarAnalyses.findAllByBuildAttemptIdOrderByIdDesc(deployment.buildAttempt.id)
                .stream().findFirst().orElse(null);

        CicdRelease release = new CicdRelease();
        release.project = deployment.project;
        release.pipeline = deployment.pipeline;
        release.build = deployment.buildAttempt.build;
        release.buildAttempt = deployment.buildAttempt;
        release.sonarqubeAnalysis = latestSonar;
        release.containerImage = deployment.containerImage;
        release.deployment = deployment;
        release.version = version;
        release.releaseNotes = releaseNotes;
        release.status = ReleaseStatus.RELEASED;
        release.releasedBy = actor;
        return releases.save(release);
    }

    private CicdDeployment getDeploymentEntity(Long id) {
        return deployments.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Deployment not found"));
    }

    public record DeploymentVerificationResult(CicdDeployment deployment, CicdRelease release) {
    }
}
