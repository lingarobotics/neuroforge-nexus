package com.neuroforge.nexus.cicd.service;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.*;
import com.neuroforge.nexus.cicd.domain.CicdEnums.*;
import com.neuroforge.nexus.cicd.integration.github.*;
import com.neuroforge.nexus.cicd.integration.jenkins.JenkinsApiClient;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Only provider-authenticated, execution-specific archives enter the reconciliation path. */
@Service
public class ExecutionEvidence {
    private final GitHubIntegrationService installations;
    private final GitHubApiClient github;
    private final JenkinsApiClient jenkins;
    private final ObjectMapper mapper;
    private final CicdProperties properties;

    public ExecutionEvidence(GitHubIntegrationService installations, GitHubApiClient github,
            JenkinsApiClient jenkins, ObjectMapper mapper, CicdProperties properties) {
        this.installations = installations;
        this.github = github;
        this.jenkins = jenkins;
        this.mapper = mapper;
        this.properties = properties;
    }

    static Map<String, Object> context(PipelineConfiguration p, String sha) {
        var repo = p.repositoryIntegration;
        require(p.enabled && p.approvalStatus == PipelineApprovalStatus.APPROVED && repo.status == RepositoryStatus.ACTIVE
                && repo.githubInstallation != null && repo.githubInstallation.lifecycleStatus == GitHubInstallationStatus.ACTIVE
                && repo.githubInstallation.connection.status == ConnectionStatus.ACTIVE);
        var snapshot = new LinkedHashMap<String, Object>();
        snapshot.put("origin", BuildExecutionService.analysisOnly(p) ? "STANDALONE" : "CICD_BUILD");
        snapshot.put("revision", sha);
        snapshot.put("repository", repo.fullName);
        snapshot.put("externalId", repo.externalRepoId);
        snapshot.put("installation", repo.githubInstallation.installationId.toString());
        snapshot.put("configuration", p.revisionNumber.toString());
        snapshot.put("job", p.workflowOrJobIdentifier);
        snapshot.put("branch", p.branch);
        snapshot.put("provider", p.executionProvider.name());
        if (p.executionProvider == ExecutionProvider.JENKINS) {
            require(p.providerConnection != null && p.providerConnection.status == ConnectionStatus.ACTIVE);
            snapshot.put("jenkins", p.providerConnection.id.toString());
        }
        if (p.sonarqubeAssociation != null) {
            var a = Hibernate.unproxy(p.sonarqubeAssociation, SonarQubeProjectAssociation.class);
            require(a.repositoryIntegration.id.equals(repo.id) && a.status == AssociationStatus.ACTIVE
                    && a.connection.status == ConnectionStatus.ACTIVE && a.project.id.equals(p.project.id));
            snapshot.put("sonar", a.id.toString());
            snapshot.put("sonarConnection", a.connection.id.toString());
            snapshot.put("server", a.connection.baseUrl.replaceFirst("/$", ""));
            snapshot.put("key", a.sonarProjectKey);
        }
        if (p.imageRepository != null) {
            var r = Hibernate.unproxy(p.imageRepository, ContainerImageRepository.class);
            require(r.repositoryIntegration != null && r.repositoryIntegration.id.equals(repo.id)
                    && r.project.id.equals(p.project.id) && r.status == AssociationStatus.ACTIVE
                    && r.registryConnection.status == ConnectionStatus.ACTIVE);
            snapshot.put("registry", r.id.toString());
            snapshot.put("registryConnection", r.registryConnection.id.toString());
            snapshot.put("image", java.net.URI.create(r.registryConnection.baseUrl).getAuthority() + "/" + r.imageRepository);
        }
        return snapshot;
    }

    JsonNode retrieve(CicdBuildAttempt a, String kind) {
        var p = a.pipeline;
        require(context(p, a.build.commitSha).equals(a.evidenceContext));
        var repo = p.repositoryIntegration;
        byte[] bytes;
        if (a.executionProvider == ExecutionProvider.GITHUB_ACTIONS) {
            require(a.githubRunId != null && a.githubRunAttempt != null);
            String token = installations.getInstallationToken(repo.githubInstallation);
            String base = repo.githubInstallation.connection.baseUrl;
            var details = github.getWorkflowRun(base, token, repo.ownerName, repo.repoName, a.githubRunId);
            var verified = GitHubWorkflowRun.verified(a, details);
            require(verified != null && verified.id() == a.githubRunId && verified.number() == a.githubRunAttempt && verified.status() == BuildStatus.SUCCEEDED
                    && ("NeuroForge " + a.correlationUuid).equals(details.get("display_title"))
                    && a.build.commitSha.equals(details.get("head_sha")));
            bytes = github.executionArtifact(base, token, repo.fullName, a.githubRunId, a.githubRunAttempt, kind);
        } else {
            require(a.jenkinsQueueId != null && a.jenkinsBuildNumber != null);
            var details = jenkins.getBuildStatus(p.providerConnection, p.workflowOrJobIdentifier, a.jenkinsBuildNumber);
            require("SUCCESS".equals(details.get("result")) && a.jenkinsQueueId.toString().equals(String.valueOf(details.get("queueId")))
                    && a.jenkinsBuildNumber.toString().equals(String.valueOf(details.get("number"))));
            bytes = jenkins.executionArtifact(p.providerConnection, p.workflowOrJobIdentifier, a.jenkinsBuildNumber, kind);
        }
        require(bytes != null && bytes.length > 0 && bytes.length <= 8192);
        JsonNode data;
        try {
            data = mapper.readTree(bytes);
        } catch (tools.jackson.core.JacksonException ex) {
            throw new IllegalArgumentException("Invalid evidence document");
        }
        validate(a, kind, data);
        return data;
    }

    void validate(CicdBuildAttempt a, String kind, JsonNode data) {
        boolean gh = a.executionProvider == ExecutionProvider.GITHUB_ACTIONS;
        require(data != null && data.isObject() && a.executionProvider.name().equals(data.path("provider").asString())
                && a.correlationUuid.equals(data.path("correlation").asString())
                && Objects.equals(a.evidenceContext.get("repository"), data.path("repository").asString())
                && a.build.commitSha.equals(data.path("revision").asString())
                && (gh ? a.githubRunId.toString() : a.jenkinsBuildNumber.toString()).equals(data.path("execution").asString())
                && (gh ? a.githubRunAttempt.toString() : "1").equals(data.path("attempt").asString()));
        if ("sonar".equals(kind)) {
            require(data.path("task").asString("").matches("[A-Za-z0-9_-]{1,128}")
                    && matchesServer(a, data.path("server").asString("").replaceFirst("/$", ""))
                    && a.evidenceContext.get("key").equals(data.path("key").asString()));
        } else {
            require("PUBLISHED".equals(data.path("outcome").asString())
                    && a.evidenceContext.get("image").equals(data.path("image").asString())
                    && data.path("digest").asString("").matches("sha256:[0-9a-f]{64}"));
        }
    }

    private boolean matchesServer(CicdBuildAttempt a, String server) {
        var context = a.evidenceContext;
        if (server.isBlank()) return false;
        if (server.equals(context.get("server"))) return true;
        // A Docker scanner can see a different address for the same approved server.
        // Never use the artifact's URL as an outbound destination.
        if (a.executionProvider != ExecutionProvider.JENKINS
                || !JenkinsApiClient.ANALYSIS_JOB.equals(context.get("job"))) return false;
        var account = properties.getSonarAccounts().get(Long.valueOf((String) context.get("sonarConnection")));
        return account != null && server.equals(account.jenkinsScannerUrl())
                && Objects.equals(account.baseUrl(), context.get("server"))
                && Objects.equals(account.projectKey(), context.get("key"));
    }

    static void require(boolean ok) {
        if (!ok) throw new IllegalArgumentException("Execution evidence mismatch");
    }
}
