package com.neuroforge.nexus.cicd.integration.sonarqube;

import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdEnums.AnalysisLifecycleStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.AssociationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DiscoveryMode;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGatePolicy;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGateStatus;
import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.domain.SonarQubeAnalysis;
import com.neuroforge.nexus.cicd.domain.SonarQubeProjectAssociation;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import com.neuroforge.nexus.cicd.repository.RepositoryIntegrationRepository;
import com.neuroforge.nexus.cicd.repository.SonarQubeAnalysisRepository;
import com.neuroforge.nexus.cicd.repository.SonarQubeProjectAssociationRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Manages SonarQube project associations, analysis tracking against exact BuildAttempts,
 * quality-gate retrieval, and policy enforcement.
 */
@Service
public class SonarQubeService {
    private final SonarQubeProjectAssociationRepository associations;
    private final SonarQubeAnalysisRepository analyses;
    private final RepositoryIntegrationRepository repositories;
    private final CicdBuildAttemptRepository attempts;
    private final ProviderConnectionService connectionService;
    private final SonarQubeApiClient sonarClient;
    private final CicdAccessService access;
    private final CicdAuditService audit;

    public SonarQubeService(
            SonarQubeProjectAssociationRepository associations,
            SonarQubeAnalysisRepository analyses,
            RepositoryIntegrationRepository repositories,
            CicdBuildAttemptRepository attempts,
            ProviderConnectionService connectionService,
            SonarQubeApiClient sonarClient,
            CicdAccessService access,
            CicdAuditService audit) {
        this.associations = associations;
        this.analyses = analyses;
        this.repositories = repositories;
        this.attempts = attempts;
        this.connectionService = connectionService;
        this.sonarClient = sonarClient;
        this.access = access;
        this.audit = audit;
    }

    public List<Map<String, Object>> discoverProjects(UserAccount actor, Long connectionId) {
        ProviderConnection conn = connectionService.getRequiredActive(connectionId, ProviderType.SONARQUBE);
        return sonarClient.discoverProjects(conn);
    }

    @Transactional(readOnly = true)
    public List<SonarQubeProjectAssociation> listAssociations(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return associations.findAllByProjectIdOrderByIdAsc(projectId);
    }

    @Transactional(readOnly = true)
    public List<SonarQubeAnalysis> listAnalysesByProject(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return analyses.findAllByAssociationProjectIdOrderByIdDesc(projectId);
    }

    @Transactional
    public SonarQubeProjectAssociation associateProject(
            UserAccount actor,
            Long connectionId,
            Long projectId,
            Long repositoryIntegrationId,
            String sonarProjectKey,
            String sonarProjectName,
            DiscoveryMode discoveryMode) {
        Project project = access.requirePipelineConfigAuthority(actor, projectId);
        ProviderConnection conn = connectionService.getRequiredActive(connectionId, ProviderType.SONARQUBE);
        RepositoryIntegration repo = repositories.findById(repositoryIntegrationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository integration not found"));
        if (!repo.project.id.equals(project.id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Repository does not belong to this project");
        }
        associations.findByConnectionIdAndSonarProjectKeyAndRepositoryIntegrationId(
                        conn.id, sonarProjectKey.trim(), repo.id)
                .ifPresent(existing -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "SonarQube project is already associated");
                });

        SonarQubeProjectAssociation assoc = new SonarQubeProjectAssociation();
        assoc.connection = conn;
        assoc.project = project;
        assoc.repositoryIntegration = repo;
        assoc.sonarProjectKey = sonarProjectKey.trim();
        assoc.sonarProjectName = sonarProjectName.trim();
        assoc.discoveryMode = discoveryMode == null ? DiscoveryMode.AUTOMATIC : discoveryMode;
        assoc.status = AssociationStatus.ACTIVE;
        assoc.associatedBy = actor;
        assoc = associations.save(assoc);

        audit.record("SONARQUBE_PROJECT_ASSOCIATED", actor, "SONARQUBE_ASSOCIATION", assoc.id.toString(),
                Map.of("projectId", project.id, "sonarProjectKey", assoc.sonarProjectKey));
        return assoc;
    }

    @Transactional
    public SonarQubeAnalysis recordAnalysis(
            UserAccount actor,
            Long associationId,
            Long buildAttemptId,
            String ceTaskId) {
        SonarQubeProjectAssociation assoc = associations.findById(associationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "SonarQube association not found"));
        access.requireProjectAccess(actor, assoc.project.id);
        CicdBuildAttempt attempt = attempts.findById(buildAttemptId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "BuildAttempt not found"));
        if (!attempt.build.project.id.equals(assoc.project.id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BuildAttempt belongs to a different project");
        }

        throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Analysis evidence must be retrieved from the approved execution provider");
    }

    @Transactional
    public SonarQubeAnalysis refreshAnalysis(UserAccount actor, Long analysisId) {
        SonarQubeAnalysis analysis = analyses.findById(analysisId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "SonarQube analysis not found"));
        access.requireProjectAccess(actor, analysis.association.project.id);
        return pollSonarQubeInternal(analysis);
    }

    @Transactional
    public SonarQubeAnalysis pollSonarQubeInternal(SonarQubeAnalysis analysis) {
        var association = org.hibernate.Hibernate.unproxy(analysis.association, SonarQubeProjectAssociation.class);
        ProviderConnection conn = association.connection;
        if (analysis.evidenceServerId == null || !analysis.evidenceServerId.equals(conn.id)
                || conn.status != com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Missing authenticated analysis origin");
        }
        var response = sonarClient.getCeTask(conn, analysis.ceTaskId);
        if (response == null || !(response.get("task") instanceof Map<?, ?> task)
                || !analysis.ceTaskId.equals(task.get("id"))
                || !association.sonarProjectKey.equals(task.get("componentKey"))) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "SonarQube task identity mismatch");
        }
        switch (String.valueOf(task.get("status"))) {
            case "PENDING", "IN_PROGRESS" -> analysis.lifecycleStatus = AnalysisLifecycleStatus.PENDING;
            case "SUCCESS" -> {
                if (!(task.get("analysisId") instanceof String id) || id.isBlank()
                        || (analysis.analysisId != null && !analysis.analysisId.equals(id))) {
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Missing or conflicting analysis ID");
                }
                analysis.analysisId = id;
                var gate = sonarClient.getQualityGateByAnalysisId(conn, id);
                if (gate == null || !(gate.get("projectStatus") instanceof Map<?, ?> result)) {
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Quality gate unavailable");
                }
                analysis.qualityGateStatus = switch (String.valueOf(result.get("status"))) {
                    case "OK" -> QualityGateStatus.PASSED;
                    case "ERROR" -> QualityGateStatus.FAILED;
                    default -> QualityGateStatus.UNKNOWN;
                };
                analysis.lifecycleStatus = AnalysisLifecycleStatus.COMPLETED;
                if (analysis.analyzedAt == null) analysis.analyzedAt = LocalDateTime.now();
            }
            case "FAILED", "CANCELED" -> {
                analysis.errorMessage = "Compute Engine " + task.get("status");
                analysis.lifecycleStatus = AnalysisLifecycleStatus.FAILED;
                analysis.qualityGateStatus = QualityGateStatus.ERROR;
            }
            default -> analysis.lifecycleStatus = AnalysisLifecycleStatus.UNKNOWN;
        }
        return analyses.save(analysis);
    }

    /**
     * Evaluates whether a BuildAttempt satisfies the pipeline's configured QualityGatePolicy.
     */
    public boolean isQualityGateSatisfied(PipelineConfiguration pipeline, CicdBuildAttempt attempt) {
        QualityGatePolicy policy = pipeline.qualityGatePolicy;
        if (policy == null || policy == QualityGatePolicy.DISABLED || policy == QualityGatePolicy.WARN_ONLY) {
            return true;
        }
        List<SonarQubeAnalysis> list = analyses.findAllByBuildAttemptIdOrderByIdDesc(attempt.id);
        if (list.isEmpty()) {
            return false;
        }
        SonarQubeAnalysis latest = list.getFirst();
        if (latest.evidenceServerId == null || latest.analysisId == null
                || latest.lifecycleStatus != AnalysisLifecycleStatus.COMPLETED) {
            return false;
        }
        if (policy == QualityGatePolicy.BLOCK_ON_FAIL) {
            return latest.qualityGateStatus == QualityGateStatus.PASSED;
        }
        if (policy == QualityGatePolicy.BLOCK_ON_FAIL_OR_ERROR) {
            return latest.qualityGateStatus == QualityGateStatus.PASSED;
        }
        return true;
    }

    private static Integer parseIntSafe(String val) {
        try {
            return Integer.valueOf(val);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static BigDecimal parseDecimalSafe(String val) {
        try {
            return new BigDecimal(val);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
