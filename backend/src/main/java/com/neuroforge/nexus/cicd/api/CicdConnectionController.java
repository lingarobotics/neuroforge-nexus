package com.neuroforge.nexus.cicd.api;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.cicd.api.CicdModels.GitHubCallbackRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.GitHubInstallationDto;
import com.neuroforge.nexus.cicd.api.CicdModels.ProviderConnectionDto;
import com.neuroforge.nexus.cicd.api.CicdModels.RegisterConnectionRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.RegisterRepositoryRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.RepositoryIntegrationDto;
import com.neuroforge.nexus.cicd.api.CicdModels.RotateConnectionSecretRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.TestConnectionRequest;
import com.neuroforge.nexus.cicd.api.CicdModels.TestConnectionResult;
import com.neuroforge.nexus.cicd.api.CicdModels.UpdateConnectionRequest;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.integration.github.GitHubIntegrationService;
import com.neuroforge.nexus.cicd.integration.jenkins.JenkinsApiClient;
import com.neuroforge.nexus.cicd.repository.RepositoryIntegrationRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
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
public class CicdConnectionController {
    private final ProviderConnectionService connections;
    private final GitHubIntegrationService gitHubService;
    private final JenkinsApiClient jenkinsClient;
    private final RepositoryIntegrationRepository repoRepository;
    private final CicdAccessService cicdAccess;
    private final AccessService access;

    public CicdConnectionController(
            ProviderConnectionService connections,
            GitHubIntegrationService gitHubService,
            JenkinsApiClient jenkinsClient,
            RepositoryIntegrationRepository repoRepository,
            CicdAccessService cicdAccess,
            AccessService access) {
        this.connections = connections;
        this.gitHubService = gitHubService;
        this.jenkinsClient = jenkinsClient;
        this.repoRepository = repoRepository;
        this.cicdAccess = cicdAccess;
        this.access = access;
    }

    @GetMapping("/connections")
    public ApiResponse<List<ProviderConnectionDto>> listConnections(
            @RequestParam(required = false) ProviderType providerType) {
        return response("Provider connections",
                connections.listAll(providerType).stream().map(ProviderConnectionDto::from).toList());
    }

    @PostMapping("/connections")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<ProviderConnectionDto> registerConnection(
            Authentication authentication,
            @Valid @RequestBody RegisterConnectionRequest request) {
        UserAccount actor = activeUser(authentication);
        ProviderConnection conn = connections.register(
                actor, request.name(), request.providerType(), request.baseUrl(),
                request.authType(), request.usernameOrAppId(),
                request.secretCredential(), request.webhookSecret(), request.privateHost());
        return response("Provider connection registered", ProviderConnectionDto.from(conn));
    }

    @PatchMapping("/connections/{connectionId}")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<ProviderConnectionDto> updateConnection(
            Authentication authentication,
            @PathVariable Long connectionId,
            @Valid @RequestBody UpdateConnectionRequest request) {
        UserAccount actor = activeUser(authentication);
        ProviderConnection conn = connections.update(
                actor, connectionId, request.name(), request.baseUrl(),
                request.authType(), request.usernameOrAppId(), request.privateHost());
        return response("Provider connection updated", ProviderConnectionDto.from(conn));
    }

    @PostMapping("/connections/test")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<TestConnectionResult> testConnection(
            Authentication authentication,
            @Valid @RequestBody TestConnectionRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Connection test completed",
                connections.testPreSave(
                        actor, request.providerType(), request.baseUrl(),
                        request.usernameOrAppId(), request.secretCredential(), request.privateHost()));
    }

    @PostMapping("/connections/{connectionId}/approve")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<ProviderConnectionDto> approveConnection(
            Authentication authentication,
            @PathVariable Long connectionId,
            @RequestParam(defaultValue = "false") boolean approvePrivateHost) {
        UserAccount actor = activeUser(authentication);
        return response("Provider connection approved",
                ProviderConnectionDto.from(connections.approve(actor, connectionId, approvePrivateHost)));
    }

    @PostMapping("/connections/{connectionId}/rotate-secret")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<ProviderConnectionDto> rotateSecret(
            Authentication authentication,
            @PathVariable Long connectionId,
            @RequestBody RotateConnectionSecretRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Credentials rotated",
                ProviderConnectionDto.from(connections.rotateCredentials(
                        actor, connectionId, request.secretCredential(), request.webhookSecret())));
    }

    @PostMapping("/connections/{connectionId}/revoke")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<ProviderConnectionDto> revokeConnection(
            Authentication authentication,
            @PathVariable Long connectionId) {
        UserAccount actor = activeUser(authentication);
        return response("Provider connection revoked",
                ProviderConnectionDto.from(connections.revoke(actor, connectionId)));
    }

    @PostMapping("/connections/{connectionId}/health-check")
    public ApiResponse<ProviderConnectionDto> checkHealth(
            Authentication authentication,
            @PathVariable Long connectionId) {
        UserAccount actor = activeUser(authentication);
        return response("Health check completed",
                ProviderConnectionDto.from(connections.checkHealth(actor, connectionId)));
    }

    // --- GitHub App & Repository Integration ---

    @GetMapping("/github/installations")
    public ApiResponse<List<GitHubInstallationDto>> listInstallations() {
        return response("GitHub App installations",
                gitHubService.listInstallations().stream().map(GitHubInstallationDto::from).toList());
    }

    @PostMapping("/github/installations/initiate")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> initiateInstallation(
            Authentication authentication,
            @RequestParam Long connectionId) {
        UserAccount actor = activeUser(authentication);
        var result = gitHubService.initiateInstallation(actor, connectionId);
        return response("GitHub App installation initiated", Map.of(
                "installation", GitHubInstallationDto.from(result.installation()),
                "installUrl", result.installUrl(),
                "stateToken", result.installation().stateToken
        ));
    }

    @PostMapping("/github/installations/callback")
    public ApiResponse<GitHubInstallationDto> installationCallback(
            Authentication authentication,
            @Valid @RequestBody GitHubCallbackRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("GitHub App callback processed",
                GitHubInstallationDto.from(gitHubService.handleCallback(
                        actor, request.stateToken(), request.installationId(), request.setupAction())));
    }

    @PostMapping("/github/installations/{installationDbId}/approve")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<GitHubInstallationDto> approveInstallation(
            Authentication authentication,
            @PathVariable Long installationDbId) {
        UserAccount actor = activeUser(authentication);
        return response("GitHub App installation approved",
                GitHubInstallationDto.from(gitHubService.approveInstallation(actor, installationDbId)));
    }

    @PostMapping("/github/installations/{installationDbId}/disconnect")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<GitHubInstallationDto> disconnectInstallation(
            Authentication authentication,
            @PathVariable Long installationDbId) {
        UserAccount actor = activeUser(authentication);
        return response("GitHub App installation disconnected",
                GitHubInstallationDto.from(gitHubService.disconnectInstallation(actor, installationDbId)));
    }

    @GetMapping("/github/installations/{installationDbId}/repositories")
    public ApiResponse<List<Map<String, Object>>> discoverGitHubRepositories(
            @PathVariable Long installationDbId) {
        return response("Accessible GitHub repositories",
                gitHubService.discoverAccessibleRepositories(installationDbId));
    }

    @GetMapping("/projects/{projectId}/repositories")
    public ApiResponse<List<RepositoryIntegrationDto>> listProjectRepositories(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        cicdAccess.requireProjectAccess(actor, projectId);
        return response("Project repository integrations",
                repoRepository.findAllByProjectIdOrderByIdAsc(projectId).stream()
                        .map(RepositoryIntegrationDto::from).toList());
    }

    @PostMapping("/projects/{projectId}/repositories")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<RepositoryIntegrationDto> registerRepository(
            Authentication authentication,
            @PathVariable Long projectId,
            @Valid @RequestBody RegisterRepositoryRequest request) {
        UserAccount actor = activeUser(authentication);
        RepositoryIntegration repo = gitHubService.registerRepository(
                actor, projectId, request.githubInstallationId(),
                request.externalRepoId(), request.ownerName(), request.repoName(),
                request.htmlUrl(), request.defaultBranch(),
                request.responsibleEmployeeUserId(), request.adminSupervisorUserId(),
                request.contributorUserIds());
        return response("Repository registered", RepositoryIntegrationDto.from(repo));
    }

    @PostMapping("/repositories/{repositoryId}/reconcile")
    public ApiResponse<RepositoryIntegrationDto> reconcileRepository(
            Authentication authentication,
            @PathVariable Long repositoryId) {
        UserAccount actor = activeUser(authentication);
        return response("Repository reconciled",
                RepositoryIntegrationDto.from(gitHubService.reconcileRepository(actor, repositoryId)));
    }

    @GetMapping("/repositories/{repositoryId}/branches")
    public ApiResponse<List<Map<String, Object>>> discoverBranches(
            Authentication authentication,
            @PathVariable Long repositoryId) {
        UserAccount actor = activeUser(authentication);
        RepositoryIntegration repo = repoRepository.findById(repositoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository not found"));
        cicdAccess.requireProjectAccess(actor, repo.project.id);
        return response("Repository branches", gitHubService.discoverBranches(repo));
    }

    @GetMapping("/repositories/{repositoryId}/workflows")
    public ApiResponse<List<Map<String, Object>>> discoverWorkflows(
            Authentication authentication,
            @PathVariable Long repositoryId) {
        UserAccount actor = activeUser(authentication);
        RepositoryIntegration repo = repoRepository.findById(repositoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository not found"));
        cicdAccess.requireProjectAccess(actor, repo.project.id);
        return response("GitHub Actions workflows", gitHubService.discoverWorkflows(repo));
    }

    // --- Jenkins Job & Parameter Discovery ---

    @GetMapping("/jenkins/connections/{connectionId}/jobs")
    public ApiResponse<List<Map<String, Object>>> discoverJenkinsJobs(@PathVariable Long connectionId) {
        ProviderConnection conn = connections.getRequiredActive(connectionId, ProviderType.JENKINS);
        return response("Jenkins jobs", jenkinsClient.discoverJobs(conn));
    }

    @GetMapping("/jenkins/connections/{connectionId}/parameters")
    public ApiResponse<List<Map<String, Object>>> discoverJenkinsJobParameters(
            @PathVariable Long connectionId,
            @RequestParam String jobPath) {
        ProviderConnection conn = connections.getRequiredActive(connectionId, ProviderType.JENKINS);
        return response("Jenkins job parameters", jenkinsClient.discoverJobParameters(conn, jobPath));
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
