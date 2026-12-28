package com.neuroforge.nexus.cicd.integration.sonarqube;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CodeAnalysisRun;
import com.neuroforge.nexus.cicd.domain.CodeAnalysisRun.RunStatus;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.domain.SonarQubeProjectAssociation;
import com.neuroforge.nexus.cicd.repository.CodeAnalysisRunRepository;
import com.neuroforge.nexus.cicd.repository.RepositoryIntegrationRepository;
import com.neuroforge.nexus.cicd.repository.SonarQubeProjectAssociationRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CodeAnalysisService {
    private final CodeAnalysisRunRepository runs;
    private final SonarQubeProjectAssociationRepository associations;
    private final RepositoryIntegrationRepository repositories;
    private final ProviderConnectionService connectionService;
    private final ScannerRunnerClient runnerClient;
    private final SonarQubeApiClient sonarClient;
    private final CicdAccessService access;
    private final CicdAuditService audit;

    public CodeAnalysisService(
            CodeAnalysisRunRepository runs,
            SonarQubeProjectAssociationRepository associations,
            RepositoryIntegrationRepository repositories,
            ProviderConnectionService connectionService,
            ScannerRunnerClient runnerClient,
            SonarQubeApiClient sonarClient,
            CicdAccessService access,
            CicdAuditService audit) {
        this.runs = runs;
        this.associations = associations;
        this.repositories = repositories;
        this.connectionService = connectionService;
        this.runnerClient = runnerClient;
        this.sonarClient = sonarClient;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<CodeAnalysisRun> listRunsByProject(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return runs.findAllByProjectIdOrderByIdDesc(projectId);
    }

    @Transactional
    public CodeAnalysisRun startRun(
            UserAccount actor,
            Long projectId,
            Long associationId,
            Long repositoryIntegrationId,
            String branch,
            String commitSha,
            Map<String, Object> analysisConfig) {
        Project project = access.requirePipelineConfigAuthority(actor, projectId);
        SonarQubeProjectAssociation assoc = associations.findById(associationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "SonarQube association not found"));
        if (!assoc.project.id.equals(project.id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Association does not belong to this project");
        }
        if (assoc.connection.status != ConnectionStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SonarQube connection is not ACTIVE");
        }
        RepositoryIntegration repo = repositories.findById(repositoryIntegrationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository integration not found"));
        if (!repo.project.id.equals(project.id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Repository does not belong to this project");
        }

        CodeAnalysisRun run = new CodeAnalysisRun();
        run.project = project;
        run.association = assoc;
        run.repositoryIntegration = repo;
        run.branch = branch.trim();
        run.commitSha = commitSha == null || commitSha.isBlank() ? null : commitSha.trim();
        run.analysisConfig = analysisConfig;
        run.status = RunStatus.QUEUED;
        run.initiatedBy = actor;
        run.startedAt = LocalDateTime.now();
        run = runs.save(run);

        try {
            String sonarToken = connectionService.decryptCredential(assoc.connection);
            Map<String, Object> payload = Map.of(
                    "runId", run.id,
                    "repoUrl", repo.htmlUrl != null ? repo.htmlUrl : "",
                    "branch", run.branch,
                    "sonarHostUrl", assoc.connection.baseUrl,
                    "sonarProjectKey", assoc.sonarProjectKey,
                    "sonarToken", sonarToken != null ? sonarToken : "");
            Map<String, Object> runnerResponse = runnerClient.submitScanJob(payload);
            if (runnerResponse != null && runnerResponse.get("jobId") != null) {
                run.runnerJobId = String.valueOf(runnerResponse.get("jobId"));
                run.status = RunStatus.RUNNING;
            }
        } catch (Exception ex) {
            run.status = RunStatus.FAILED;
            run.failureCategory = "RUNNER_DISPATCH_FAILED";
            run.failureMessage = "Scanner runner unavailable: " + ex.getClass().getSimpleName();
            run.completedAt = LocalDateTime.now();
        }
        run = runs.save(run);
        audit.record("CODE_ANALYSIS_RUN_STARTED", actor, "CODE_ANALYSIS_RUN", run.id.toString(),
                Map.of("projectId", project.id, "status", run.status.name()));
        return run;
    }

    public Map<String, Object> getProjectMeasures(UserAccount actor, Long projectId, Long associationId) {
        access.requireProjectAccess(actor, projectId);
        SonarQubeProjectAssociation assoc = associations.findById(associationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "SonarQube association not found"));
        if (!assoc.project.id.equals(projectId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Association does not belong to this project");
        }
        ProviderConnection conn = assoc.connection;
        return sonarClient.getComponentMeasures(conn, assoc.sonarProjectKey);
    }
}
