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
    private final com.neuroforge.nexus.cicd.service.BuildExecutionService builds;
    private final SonarQubeApiClient sonarClient;
    private final CicdAccessService access;
    private final CicdAuditService audit;

    private final com.neuroforge.nexus.cicd.service.PipelineService pipelines;
    private final org.springframework.context.ApplicationEventPublisher events;

    public CodeAnalysisService(
            com.neuroforge.nexus.cicd.service.PipelineService pipelines,
            org.springframework.context.ApplicationEventPublisher events,
            CodeAnalysisRunRepository runs,
            SonarQubeProjectAssociationRepository associations,
            RepositoryIntegrationRepository repositories,
            ProviderConnectionService connectionService,
            com.neuroforge.nexus.cicd.service.BuildExecutionService builds,
            SonarQubeApiClient sonarClient,
            CicdAccessService access,
            CicdAuditService audit) {
        this.pipelines = pipelines;
        this.events = events;
        this.runs = runs;
        this.associations = associations;
        this.repositories = repositories;
        this.connectionService = connectionService;
        this.builds = builds;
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
            Map<String, Object> analysisConfig, Long pipelineId) {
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

        if (pipelineId == null || (analysisConfig != null && !analysisConfig.isEmpty())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select an approved analysis pipeline without custom commands");
        }
        var pipeline = pipelines.getPipelineEntity(pipelineId);
        var mapping = org.hibernate.Hibernate.unproxy(pipeline.sonarqubeAssociation, SonarQubeProjectAssociation.class);
        if (!pipeline.project.id.equals(projectId) || !pipeline.repositoryIntegration.id.equals(repo.id)
                || !assoc.repositoryIntegration.id.equals(repo.id) || !pipeline.branch.equals(branch)
                || mapping == null || !mapping.id.equals(associationId) || pipeline.imageRepository != null
                || assoc.status != com.neuroforge.nexus.cicd.domain.CicdEnums.AssociationStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Analysis must match the approved repository, branch and project");
        }
        if (!sonarClient.matchesProject(assoc.connection, assoc.sonarProjectKey)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SonarQube project could not be confirmed");
        }
        var attempt = builds.prepareAnalysis(actor, pipeline);
        CodeAnalysisRun run = new CodeAnalysisRun();
        run.project = project;
        run.association = assoc;
        run.repositoryIntegration = repo;
        run.branch = branch.trim();
        run.executionAttemptId = attempt.id();
        run.runnerJobId = attempt.correlationUuid();
        run.status = RunStatus.QUEUED;
        run.initiatedBy = actor;
        run.startedAt = LocalDateTime.now();
        run.commitSha = builds.getBuildEntity(attempt.buildId()).commitSha;
        if (commitSha != null && !commitSha.isBlank() && !commitSha.equals(run.commitSha)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Revision differs from the approved branch head");
        }
        run = runs.save(run);
        events.publishEvent(new AnalysisQueued(attempt.id()));
        audit.record("CODE_ANALYSIS_RUN_STARTED", actor, "CODE_ANALYSIS_RUN", run.id.toString(),
                Map.of("projectId", project.id, "status", run.status.name()));
        return run;
    }

    public record AnalysisQueued(Long attemptId) {}

    @org.springframework.transaction.event.TransactionalEventListener
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void dispatch(AnalysisQueued event) {
        builds.dispatchAnalysis(event.attemptId());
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
