package com.neuroforge.nexus.cicd.service;

import com.neuroforge.nexus.cicd.domain.CicdEnums.DiscoveryMode;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import com.neuroforge.nexus.cicd.domain.CicdEnums.PipelineApprovalStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGatePolicy;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryStatus;
import com.neuroforge.nexus.cicd.domain.ContainerImageRepository;
import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import com.neuroforge.nexus.cicd.domain.PipelineRevision;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.domain.SonarQubeProjectAssociation;
import com.neuroforge.nexus.cicd.repository.ContainerImageRepositoryRepository;
import com.neuroforge.nexus.cicd.repository.PipelineConfigurationRepository;
import com.neuroforge.nexus.cicd.repository.PipelineRevisionRepository;
import com.neuroforge.nexus.cicd.repository.RepositoryIntegrationRepository;
import com.neuroforge.nexus.cicd.repository.SonarQubeProjectAssociationRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.hibernate.Hibernate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Manages provider-independent pipeline configurations, revisions,
 * input schemas, quality-gate policies, and administrator approvals.
 */
@Service
public class PipelineService {
    private final PipelineConfigurationRepository pipelines;
    private final PipelineRevisionRepository revisions;
    private final RepositoryIntegrationRepository repositories;
    private final ProviderConnectionService connectionService;
    private final SonarQubeProjectAssociationRepository sonarAssociations;
    private final ContainerImageRepositoryRepository imageRepositories;
    private final CicdAccessService access;
    private final CicdAuditService audit;

    public PipelineService(
            PipelineConfigurationRepository pipelines,
            PipelineRevisionRepository revisions,
            RepositoryIntegrationRepository repositories,
            ProviderConnectionService connectionService,
            SonarQubeProjectAssociationRepository sonarAssociations,
            ContainerImageRepositoryRepository imageRepositories,
            CicdAccessService access,
            CicdAuditService audit) {
        this.pipelines = pipelines;
        this.revisions = revisions;
        this.repositories = repositories;
        this.connectionService = connectionService;
        this.sonarAssociations = sonarAssociations;
        this.imageRepositories = imageRepositories;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<PipelineConfiguration> listByProject(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return pipelines.findAllByProjectIdOrderByIdAsc(projectId);
    }

    @Transactional(readOnly = true)
    public PipelineConfiguration getById(UserAccount actor, Long pipelineId) {
        PipelineConfiguration pipeline = getPipelineEntity(pipelineId);
        access.requireProjectAccess(actor, pipeline.project.id);
        return pipeline;
    }

    @Transactional(readOnly = true)
    public List<PipelineRevision> listRevisions(UserAccount actor, Long pipelineId) {
        PipelineConfiguration pipeline = getPipelineEntity(pipelineId);
        access.requireProjectAccess(actor, pipeline.project.id);
        return revisions.findAllByPipelineIdOrderByRevisionNumberDesc(pipelineId);
    }

    @Transactional
    public PipelineConfiguration create(
            UserAccount actor,
            Long projectId,
            Long repositoryIntegrationId,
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
            Long imageRepositoryId) {
        Project project = access.requirePipelineConfigAuthority(actor, projectId);
        RepositoryIntegration repo = repositories.findById(repositoryIntegrationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository integration not found"));
        if (!repo.project.id.equals(project.id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Repository does not belong to this project");
        }
        if (repo.status != RepositoryStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Repository integration is not ACTIVE");
        }

        ProviderConnection conn = resolveExecutionConnection(executionProvider, providerConnectionId, repo);
        SonarQubeProjectAssociation sonarAssoc = resolveSonarAssociation(sonarqubeAssociationId, project.id);
        ContainerImageRepository imageRepo = resolveImageRepository(imageRepositoryId, project.id);

        PipelineConfiguration pipeline = new PipelineConfiguration();
        pipeline.project = project;
        pipeline.repositoryIntegration = repo;
        pipeline.name = name.trim();
        pipeline.executionProvider = executionProvider;
        pipeline.providerConnection = conn;
        pipeline.workflowOrJobIdentifier = workflowOrJobIdentifier.trim();
        pipeline.discoveryMode = discoveryMode == null ? DiscoveryMode.AUTOMATIC : discoveryMode;
        pipeline.branch = branch.trim();
        pipeline.folderPath = folderPath == null || folderPath.isBlank() ? null : folderPath.trim();
        pipeline.inputSchema = inputSchema;
        pipeline.defaultParameters = defaultParameters;
        pipeline.qualityGatePolicy = qualityGatePolicy == null ? QualityGatePolicy.WARN_ONLY : qualityGatePolicy;
        pipeline.sonarqubeAssociation = sonarAssoc;
        pipeline.imageRepository = imageRepo;
        pipeline.revisionNumber = 1;
        pipeline.approvalStatus = PipelineApprovalStatus.PENDING_APPROVAL;
        pipeline.enabled = false;
        pipeline.configuredBy = actor;
        pipeline = pipelines.save(pipeline);

        saveRevision(pipeline, actor, "Initial pipeline configuration");
        audit.record("PIPELINE_CREATED", actor, "PIPELINE", pipeline.id.toString(),
                Map.of("projectId", project.id, "provider", executionProvider.name()));
        return pipeline;
    }

    @Transactional
    public PipelineConfiguration update(
            UserAccount actor,
            Long pipelineId,
            String branch,
            String workflowOrJobIdentifier,
            String folderPath,
            Map<String, Object> inputSchema,
            Map<String, Object> defaultParameters,
            QualityGatePolicy qualityGatePolicy,
            Long sonarqubeAssociationId,
            Long imageRepositoryId,
            String changeSummary) {
        PipelineConfiguration pipeline = getPipelineEntity(pipelineId);
        access.requirePipelineConfigAuthority(actor, pipeline.project.id);

        if (branch != null && !branch.isBlank()) {
            pipeline.branch = branch.trim();
        }
        if (workflowOrJobIdentifier != null && !workflowOrJobIdentifier.isBlank()) {
            pipeline.workflowOrJobIdentifier = workflowOrJobIdentifier.trim();
        }
        if (folderPath != null) {
            pipeline.folderPath = folderPath.isBlank() ? null : folderPath.trim();
        }
        if (inputSchema != null) {
            pipeline.inputSchema = inputSchema;
        }
        if (defaultParameters != null) {
            pipeline.defaultParameters = defaultParameters;
        }
        if (qualityGatePolicy != null) {
            pipeline.qualityGatePolicy = qualityGatePolicy;
        }
        if (sonarqubeAssociationId != null) {
            pipeline.sonarqubeAssociation = resolveSonarAssociation(sonarqubeAssociationId, pipeline.project.id);
        }
        if (imageRepositoryId != null) {
            pipeline.imageRepository = resolveImageRepository(imageRepositoryId, pipeline.project.id);
        }

        pipeline.revisionNumber = pipeline.revisionNumber + 1;
        pipeline.approvalStatus = PipelineApprovalStatus.PENDING_APPROVAL;
        pipeline.enabled = false;
        pipeline.approvedBy = null;
        pipeline.approvedAt = null;
        pipeline = pipelines.save(pipeline);

        saveRevision(pipeline, actor, changeSummary == null ? "Updated pipeline configuration" : changeSummary);
        audit.record("PIPELINE_UPDATED", actor, "PIPELINE", pipeline.id.toString(),
                Map.of("revision", pipeline.revisionNumber));
        return pipeline;
    }

    @Transactional
    public PipelineConfiguration approve(UserAccount actor, Long pipelineId, boolean enableImmediately) {
        access.requireAdmin(actor, "approve pipeline configurations");
        PipelineConfiguration pipeline = getPipelineEntity(pipelineId);
        pipeline.approvalStatus = PipelineApprovalStatus.APPROVED;
        pipeline.enabled = enableImmediately;
        pipeline.approvedBy = actor;
        pipeline.approvedAt = LocalDateTime.now();
        pipeline = pipelines.save(pipeline);

        List<PipelineRevision> revs = revisions.findAllByPipelineIdOrderByRevisionNumberDesc(pipeline.id);
        if (!revs.isEmpty()) {
            PipelineRevision latest = revs.getFirst();
            latest.approvalStatus = PipelineApprovalStatus.APPROVED;
            latest.approvedBy = actor;
            latest.approvedAt = pipeline.approvedAt;
            revisions.save(latest);
        }

        audit.record("PIPELINE_APPROVED", actor, "PIPELINE", pipeline.id.toString(),
                Map.of("revision", pipeline.revisionNumber, "enabled", pipeline.enabled));
        return pipeline;
    }

    @Transactional
    public PipelineConfiguration setEnabled(UserAccount actor, Long pipelineId, boolean enabled) {
        access.requirePipelineConfigAuthority(actor, getPipelineEntity(pipelineId).project.id);
        PipelineConfiguration pipeline = getPipelineEntity(pipelineId);
        if (enabled && pipeline.approvalStatus != PipelineApprovalStatus.APPROVED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Pipeline must be APPROVED by an administrator before it can be enabled");
        }
        pipeline.enabled = enabled;
        pipeline = pipelines.save(pipeline);
        audit.record(enabled ? "PIPELINE_ENABLED" : "PIPELINE_DISABLED", actor, "PIPELINE", pipeline.id.toString(),
                Map.of("enabled", enabled));
        return pipeline;
    }

    public PipelineConfiguration getPipelineEntity(Long pipelineId) {
        return pipelines.findById(pipelineId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pipeline configuration not found"));
    }

    private ProviderConnection resolveExecutionConnection(
            ExecutionProvider provider, Long connectionId, RepositoryIntegration repo) {
        if (provider == ExecutionProvider.JENKINS) {
            if (connectionId == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Jenkins pipelines require an active Jenkins provider connection");
            }
            return connectionService.getRequiredActive(connectionId, ProviderType.JENKINS);
        }
        if (connectionId != null) {
            return connectionService.getRequiredActive(connectionId, ProviderType.GITHUB_APP);
        }
        return repo.githubInstallation != null ? repo.githubInstallation.connection : null;
    }

    private SonarQubeProjectAssociation resolveSonarAssociation(Long assocId, Long projectId) {
        if (assocId == null) {
            return null;
        }
        SonarQubeProjectAssociation assoc = sonarAssociations.findById(assocId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "SonarQube association not found"));
        assoc = Hibernate.unproxy(assoc, SonarQubeProjectAssociation.class);
        if (!assoc.project.id.equals(projectId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SonarQube association belongs to another project");
        }
        return assoc;
    }

    private ContainerImageRepository resolveImageRepository(Long repoId, Long projectId) {
        if (repoId == null) {
            return null;
        }
        ContainerImageRepository imageRepo = imageRepositories.findById(repoId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Container image repository not found"));
        imageRepo = Hibernate.unproxy(imageRepo, ContainerImageRepository.class);
        if (!imageRepo.project.id.equals(projectId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image repository belongs to another project");
        }
        return imageRepo;
    }

    private void saveRevision(PipelineConfiguration pipeline, UserAccount actor, String summary) {
        PipelineRevision rev = new PipelineRevision();
        rev.pipeline = pipeline;
        rev.revisionNumber = pipeline.revisionNumber;
        rev.branch = pipeline.branch;
        rev.workflowOrJobIdentifier = pipeline.workflowOrJobIdentifier;
        rev.folderPath = pipeline.folderPath;
        rev.inputSchema = pipeline.inputSchema;
        rev.defaultParameters = pipeline.defaultParameters;
        rev.qualityGatePolicy = pipeline.qualityGatePolicy;
        rev.changedBy = actor;
        rev.changeSummary = summary;
        rev.approvalStatus = pipeline.approvalStatus;
        revisions.save(rev);
    }
}
