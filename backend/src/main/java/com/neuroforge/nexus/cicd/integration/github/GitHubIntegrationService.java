package com.neuroforge.nexus.cicd.integration.github;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.CicdEnums.GitHubInstallationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryStatus;
import com.neuroforge.nexus.cicd.domain.GitHubAppInstallation;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryContributor;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.repository.GitHubAppInstallationRepository;
import com.neuroforge.nexus.cicd.repository.RepositoryContributorRepository;
import com.neuroforge.nexus.cicd.repository.RepositoryIntegrationRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Manages GitHub App installation lifecycle, repository discovery,
 * project-scoped repository registration, and rename/transfer reconciliation.
 */
@Service
public class GitHubIntegrationService {
    private final GitHubAppInstallationRepository installations;
    private final RepositoryIntegrationRepository repositories;
    private final RepositoryContributorRepository contributors;
    private final ProviderConnectionService connectionService;
    private final GitHubApiClient gitHubClient;
    private final UserRepository users;
    private final CicdAccessService access;
    private final CicdAuditService audit;
    private final CicdProperties properties;

    public GitHubIntegrationService(
            GitHubAppInstallationRepository installations,
            RepositoryIntegrationRepository repositories,
            RepositoryContributorRepository contributors,
            ProviderConnectionService connectionService,
            GitHubApiClient gitHubClient,
            UserRepository users,
            CicdAccessService access,
            CicdAuditService audit,
            CicdProperties properties) {
        this.installations = installations;
        this.repositories = repositories;
        this.contributors = contributors;
        this.connectionService = connectionService;
        this.gitHubClient = gitHubClient;
        this.users = users;
        this.access = access;
        this.audit = audit;
        this.properties = properties;
    }

    @Transactional
    public InstallationInitiationResult initiateInstallation(UserAccount actor, Long connectionId) {
        access.requireGitHubInstallationInitiator(actor);
        ProviderConnection conn = connectionService.getRequiredActive(connectionId, ProviderType.GITHUB_APP);

        GitHubAppInstallation installation = new GitHubAppInstallation();
        installation.connection = conn;
        installation.stateToken = UUID.randomUUID().toString();
        installation.lifecycleStatus = GitHubInstallationStatus.INITIATED;
        installation.initiatedBy = actor;
        installation = installations.save(installation);

        String slug = properties.getGithubAppSlug();
        String installUrl = (slug == null || slug.isBlank())
                ? properties.getGithubWebBaseUrl() + "/apps"
                : properties.getGithubWebBaseUrl() + "/apps/" + slug + "/installations/new?state=" + installation.stateToken;

        audit.record("GITHUB_APP_INSTALL_INITIATED", actor, "GITHUB_INSTALLATION", installation.id.toString(),
                Map.of("connectionId", conn.id));
        return new InstallationInitiationResult(installation, installUrl);
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public GitHubAppInstallation handleCallback(
            UserAccount actor, String stateToken, Long installationId, String setupAction) {
        GitHubAppInstallation installation = installations.findByStateTokenForUpdate(stateToken)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invalid GitHub installation state token"));
        if (!installation.initiatedBy.id.equals(actor.id) && actor.role != AppRole.ADMIN) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Callback user does not match the installation initiator");
        }
        if (installation.lifecycleStatus == GitHubInstallationStatus.REVOKED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Revoked installation cannot accept callback");
        }
        if ("cancel".equalsIgnoreCase(setupAction)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "GitHub App installation was cancelled");
        }
        if (installationId == null || installationId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid GitHub installationId is required");
        }
        if (installation.lifecycleStatus != GitHubInstallationStatus.INITIATED) {
            if (installation.installationId != null && installation.installationId.equals(installationId)) {
                return installation;
            }
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "GitHub installation state token has already been used for another installation");
        }
        if (installation.createdAt != null
                && installation.createdAt.isBefore(LocalDateTime.now().minusMinutes(30))) {
            throw new ResponseStatusException(HttpStatus.GONE, "GitHub installation state token has expired");
        }
        installations.findByInstallationId(installationId).ifPresent(existing -> {
            if (!existing.id.equals(installation.id)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "GitHub installation ID is already registered");
            }
        });

        installation.installationId = installationId;
        installation.lifecycleStatus = GitHubInstallationStatus.AUTHORIZED;

        String privateKey = connectionService.decryptCredential(installation.connection);
        if (privateKey != null && !privateKey.isBlank() && installation.connection.usernameOrAppId != null) {
            Map<String, Object> remote = gitHubClient.getInstallation(
                    installation.connection.baseUrl,
                    installation.connection.usernameOrAppId,
                    privateKey,
                    installationId);
            if (remote != null) {
                if (remote.get("account") instanceof Map<?, ?> account) {
                    installation.accountLogin = String.valueOf(account.get("login"));
                    installation.accountType = String.valueOf(account.get("type"));
                }
                if (remote.get("repository_selection") != null) {
                    installation.repositorySelection = String.valueOf(remote.get("repository_selection"));
                }
                if (remote.get("permissions") instanceof Map<?, ?> perms) {
                    installation.permissionsSnapshot = (Map<String, Object>) perms;
                }
            }
        }
        installation.lifecycleStatus = GitHubInstallationStatus.PENDING_APPROVAL;
        GitHubAppInstallation saved = installations.save(installation);

        audit.record("GITHUB_APP_INSTALL_CALLBACK", actor, "GITHUB_INSTALLATION", saved.id.toString(),
                Map.of("installationId", installationId, "setupAction", setupAction == null ? "" : setupAction));
        return saved;
    }

    @Transactional
    public GitHubAppInstallation approveInstallation(UserAccount actor, Long installationDbId) {
        access.requireAdmin(actor, "approve GitHub App installations");
        GitHubAppInstallation installation = getInstallation(installationDbId);
        if (installation.installationId == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Installation has not completed GitHub authorization");
        }
        if (installation.lifecycleStatus == GitHubInstallationStatus.REVOKED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Revoked installation cannot be approved");
        }
        installation.lifecycleStatus = GitHubInstallationStatus.ACTIVE;
        installation.approvedBy = actor;
        installation.approvedAt = LocalDateTime.now();
        GitHubAppInstallation saved = installations.save(installation);

        audit.record("GITHUB_APP_INSTALL_APPROVED", actor, "GITHUB_INSTALLATION", saved.id.toString(),
                Map.of("installationId", saved.installationId));
        return saved;
    }

    @Transactional
    public GitHubAppInstallation disconnectInstallation(UserAccount actor, Long installationDbId) {
        access.requireAdmin(actor, "disconnect GitHub App integrations");
        GitHubAppInstallation installation = getInstallation(installationDbId);
        installation.lifecycleStatus = GitHubInstallationStatus.REVOKED;
        installation.revokedBy = actor;
        installation.revokedAt = LocalDateTime.now();
        GitHubAppInstallation saved = installations.save(installation);

        List<RepositoryIntegration> linkedRepos = repositories.findAllByGithubInstallationId(saved.id);
        for (RepositoryIntegration repo : linkedRepos) {
            repo.status = RepositoryStatus.REVOKED;
            repositories.save(repo);
        }

        audit.record("GITHUB_APP_INSTALL_DISCONNECTED", actor, "GITHUB_INSTALLATION", saved.id.toString(),
                Map.of("revokedRepositories", linkedRepos.size()));
        return saved;
    }

    @Transactional(readOnly = true)
    public List<GitHubAppInstallation> listInstallations() {
        return installations.findAllByOrderByIdDesc();
    }

    public List<Map<String, Object>> discoverAccessibleRepositories(Long installationDbId) {
        GitHubAppInstallation installation = getActiveInstallation(installationDbId);
        String token = getInstallationToken(installation);
        return gitHubClient.listInstallationRepositories(installation.connection.baseUrl, token);
    }

    public List<Map<String, Object>> discoverBranches(RepositoryIntegration repo) {
        if (repo.githubInstallation == null || repo.status != RepositoryStatus.ACTIVE) {
            return List.of();
        }
        String token = getInstallationToken(repo.githubInstallation);
        return gitHubClient.listBranches(repo.githubInstallation.connection.baseUrl, token, repo.ownerName, repo.repoName);
    }

    public List<Map<String, Object>> discoverWorkflows(RepositoryIntegration repo) {
        if (repo.githubInstallation == null || repo.status != RepositoryStatus.ACTIVE) {
            return List.of();
        }
        String token = getInstallationToken(repo.githubInstallation);
        return gitHubClient.listWorkflows(repo.githubInstallation.connection.baseUrl, token, repo.ownerName, repo.repoName);
    }

    @Transactional
    public RepositoryIntegration registerRepository(
            UserAccount actor,
            Long projectId,
            Long installationDbId,
            String externalRepoId,
            String ownerName,
            String repoName,
            String htmlUrl,
            String defaultBranch,
            String responsibleEmployeeUserId,
            String adminSupervisorUserId,
            List<String> contributorUserIds) {
        Project project = access.requireRepositoryRegistrationAuthority(actor, projectId);

        if (repositories.existsByProviderTypeAndExternalRepoId(RepositoryProviderType.GITHUB, externalRepoId.trim())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This external repository is already registered to a NeuroForge project");
        }

        GitHubAppInstallation installation = installationDbId == null ? null : getActiveInstallation(installationDbId);

        UserAccount responsible = resolveActiveUser(responsibleEmployeeUserId, "Responsible employee not found");
        if (responsible.employmentStatus != EmploymentStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Responsible employee for repository integration must have ACTIVE employment status");
        }
        if (responsible.role != AppRole.ADMIN && responsible.role != AppRole.PROJECT_MANAGER) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Responsible employee for repository integration must hold ADMIN or PROJECT_MANAGER role");
        }

        UserAccount pmOwner = project.owner.role == AppRole.PROJECT_MANAGER ? project.owner : responsible;
        UserAccount adminSupervisor = null;
        if (adminSupervisorUserId != null && !adminSupervisorUserId.isBlank()) {
            adminSupervisor = resolveActiveUser(adminSupervisorUserId, "Admin supervisor not found");
            if (adminSupervisor.role != AppRole.ADMIN) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Admin supervisor must hold ADMIN role");
            }
        } else if (actor.role == AppRole.ADMIN) {
            adminSupervisor = actor;
        }

        RepositoryIntegration repo = new RepositoryIntegration();
        repo.project = project;
        repo.providerType = RepositoryProviderType.GITHUB;
        repo.githubInstallation = installation;
        repo.externalRepoId = externalRepoId.trim();
        repo.ownerName = ownerName.trim();
        repo.repoName = repoName.trim();
        repo.fullName = repo.ownerName + "/" + repo.repoName;
        repo.htmlUrl = htmlUrl.trim();
        repo.defaultBranch = defaultBranch == null || defaultBranch.isBlank() ? null : defaultBranch.trim();
        repo.status = RepositoryStatus.ACTIVE;
        repo.registeredBy = actor;
        repo.responsibleEmployee = responsible;
        repo.pmOwner = pmOwner;
        repo.adminSupervisor = adminSupervisor;
        repo.lastReconciledAt = LocalDateTime.now();
        repo = repositories.save(repo);

        if (contributorUserIds != null) {
            for (String userId : contributorUserIds) {
                if (userId != null && !userId.isBlank()) {
                    UserAccount contributorUser = resolveActiveUser(userId.trim(), "Contributor user not found: " + userId);
                    RepositoryContributor rc = new RepositoryContributor();
                    rc.repositoryIntegration = repo;
                    rc.user = contributorUser;
                    rc.assignedBy = actor;
                    contributors.save(rc);
                }
            }
        }

        audit.record("REPOSITORY_REGISTERED", actor, "REPOSITORY_INTEGRATION", repo.id.toString(),
                Map.of("projectId", project.id, "externalRepoId", repo.externalRepoId, "fullName", repo.fullName));
        return repo;
    }

    @Transactional
    public RepositoryIntegration reconcileRepository(UserAccount actor, Long repositoryId) {
        RepositoryIntegration repo = repositories.findById(repositoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository integration not found"));
        access.requireProjectAccess(actor, repo.project.id);

        if (repo.githubInstallation == null || repo.githubInstallation.lifecycleStatus != GitHubInstallationStatus.ACTIVE) {
            repo.status = RepositoryStatus.UNAVAILABLE;
            repo.lastReconciledAt = LocalDateTime.now();
            return repositories.save(repo);
        }
        try {
            String token = getInstallationToken(repo.githubInstallation);
            Map<String, Object> remote = gitHubClient.getRepositoryById(
                    repo.githubInstallation.connection.baseUrl, token, repo.externalRepoId);
            if (remote != null) {
                String remoteFullName = String.valueOf(remote.get("full_name"));
                String[] parts = remoteFullName.split("/", 2);
                if (parts.length == 2) {
                    repo.ownerName = parts[0];
                    repo.repoName = parts[1];
                }
                if (!remoteFullName.equals(repo.fullName)) {
                    repo.fullName = remoteFullName;
                    repo.status = RepositoryStatus.ACTIVE;
                }
                if (remote.get("html_url") != null) {
                    repo.htmlUrl = String.valueOf(remote.get("html_url"));
                }
                if (remote.get("default_branch") != null) {
                    repo.defaultBranch = String.valueOf(remote.get("default_branch"));
                }
            }
        } catch (Exception ex) {
            repo.status = RepositoryStatus.UNAVAILABLE;
        }
        repo.lastReconciledAt = LocalDateTime.now();
        return repositories.save(repo);
    }

    public String getInstallationToken(GitHubAppInstallation installation) {
        if (installation.lifecycleStatus != GitHubInstallationStatus.ACTIVE || installation.installationId == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "GitHub App installation is not ACTIVE");
        }
        String privateKey = connectionService.decryptCredential(installation.connection);
        if (privateKey == null || privateKey.isBlank() || installation.connection.usernameOrAppId == null) {
            throw new ResponseStatusException(
                    HttpStatus.PRECONDITION_FAILED,
                    "GitHub App credentials (App ID and private key) are not configured on the connection");
        }
        return gitHubClient.createInstallationAccessToken(
                installation.connection.baseUrl,
                installation.connection.usernameOrAppId,
                privateKey,
                installation.installationId);
    }

    private GitHubAppInstallation getInstallation(Long id) {
        return installations.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub installation not found"));
    }

    private GitHubAppInstallation getActiveInstallation(Long id) {
        GitHubAppInstallation installation = getInstallation(id);
        if (installation.lifecycleStatus != GitHubInstallationStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "GitHub App installation must be ACTIVE (current: " + installation.lifecycleStatus + ")");
        }
        return installation;
    }

    private UserAccount resolveActiveUser(String userId, String notFoundMessage) {
        return users.findByUserId(userId)
                .filter(u -> u.employmentStatus != EmploymentStatus.TERMINATED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, notFoundMessage));
    }

    public record InstallationInitiationResult(GitHubAppInstallation installation, String installUrl) {
    }
}
