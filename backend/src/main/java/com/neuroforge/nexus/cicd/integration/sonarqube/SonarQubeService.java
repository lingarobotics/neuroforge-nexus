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

        SonarQubeAnalysis analysis = new SonarQubeAnalysis();
        analysis.association = assoc;
        analysis.buildAttempt = attempt;
        analysis.ceTaskId = ceTaskId == null || ceTaskId.isBlank() ? null : ceTaskId.trim();
        analysis.lifecycleStatus = analysis.ceTaskId != null
                ? AnalysisLifecycleStatus.PENDING
                : AnalysisLifecycleStatus.NOT_STARTED;
        analysis.qualityGateStatus = QualityGateStatus.UNKNOWN;
        analysis = analyses.save(analysis);

        if (analysis.ceTaskId != null) {
            return pollSonarQubeInternal(analysis);
        }
        return analysis;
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
        ProviderConnection conn = analysis.association.connection;
        try {
            if (analysis.ceTaskId != null && !analysis.ceTaskId.isBlank()) {
                Map<String, Object> ceResponse = sonarClient.getCeTask(conn, analysis.ceTaskId);
                if (ceResponse != null && ceResponse.get("task") instanceof Map<?, ?> task) {
                    String ceStatus = task.get("status") == null ? "UNKNOWN" : String.valueOf(task.get("status"));
                    if (task.get("analysisId") != null) {
                        analysis.analysisId = String.valueOf(task.get("analysisId"));
                    }
                    switch (ceStatus.toUpperCase()) {
                        case "PENDING", "IN_PROGRESS" -> analysis.lifecycleStatus = AnalysisLifecycleStatus.PENDING;
                        case "SUCCESS" -> analysis.lifecycleStatus = AnalysisLifecycleStatus.COMPLETED;
                        case "FAILED" -> {
                            analysis.lifecycleStatus = AnalysisLifecycleStatus.FAILED;
                            analysis.qualityGateStatus = QualityGateStatus.ERROR;
                            analysis.errorMessage = task.get("errorMessage") == null
                                    ? "SonarQube CE task failed"
                                    : String.valueOf(task.get("errorMessage"));
                        }
                        case "CANCELED" -> {
                            analysis.lifecycleStatus = AnalysisLifecycleStatus.ERRORED;
                            analysis.qualityGateStatus = QualityGateStatus.UNKNOWN;
                        }
                        default -> analysis.lifecycleStatus = AnalysisLifecycleStatus.UNKNOWN;
                    }
                }
            }

            if (analysis.lifecycleStatus == AnalysisLifecycleStatus.COMPLETED) {
                Map<String, Object> gateResponse = analysis.analysisId != null
                        ? sonarClient.getQualityGateByAnalysisId(conn, analysis.analysisId)
                        : sonarClient.getQualityGateByProjectKey(conn, analysis.association.sonarProjectKey);
                if (gateResponse != null && gateResponse.get("projectStatus") instanceof Map<?, ?> ps) {
                    String status = ps.get("status") == null ? "UNKNOWN" : String.valueOf(ps.get("status"));
                    analysis.qualityGateStatus = switch (status.toUpperCase()) {
                        case "OK" -> QualityGateStatus.PASSED;
                        case "ERROR", "WARN" -> QualityGateStatus.FAILED;
                        default -> QualityGateStatus.UNKNOWN;
                    };
                }
                populateMeasures(analysis, conn);
                analysis.analyzedAt = LocalDateTime.now();
            }
        } catch (Exception ex) {
            analysis.errorMessage = ex.getMessage();
            if (analysis.lifecycleStatus == AnalysisLifecycleStatus.NOT_STARTED) {
                analysis.lifecycleStatus = AnalysisLifecycleStatus.UNKNOWN;
            }
        }
        return analyses.save(analysis);
    }

    @SuppressWarnings("unchecked")
    private void populateMeasures(SonarQubeAnalysis analysis, ProviderConnection conn) {
        Map<String, Object> measuresResp = sonarClient.getComponentMeasures(conn, analysis.association.sonarProjectKey);
        if (measuresResp == null || !(measuresResp.get("component") instanceof Map<?, ?> comp)) {
            return;
        }
        if (!(comp.get("measures") instanceof List<?> measures)) {
            return;
        }
        Map<String, Object> raw = new LinkedHashMap<>();
        for (Object mObj : measures) {
            if (mObj instanceof Map<?, ?> m) {
                String metric = String.valueOf(m.get("metric"));
                String val = m.get("value") == null ? null : String.valueOf(m.get("value"));
                raw.put(metric, val);
                if (val == null) {
                    continue;
                }
                switch (metric) {
                    case "bugs" -> analysis.bugs = parseIntSafe(val);
                    case "vulnerabilities" -> analysis.vulnerabilities = parseIntSafe(val);
                    case "code_smells" -> analysis.codeSmells = parseIntSafe(val);
                    case "coverage" -> analysis.coverage = parseDecimalSafe(val);
                    case "duplicated_lines_density" -> analysis.duplicatedLinesDensity = parseDecimalSafe(val);
                    case "sqale_rating" -> analysis.maintainabilityRating = val;
                    default -> {
                    }
                }
            }
        }
        analysis.rawMetrics = raw;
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
        if (latest.lifecycleStatus != AnalysisLifecycleStatus.COMPLETED) {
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
