package com.neuroforge.nexus.cicd.service;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.CicdEnums.AssociationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.HealthStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.integration.github.GitHubApiClient;
import com.neuroforge.nexus.cicd.integration.sonarqube.SonarQubeApiClient;
import com.neuroforge.nexus.cicd.repository.ProviderConnectionRepository;
import com.neuroforge.nexus.cicd.repository.SonarQubeProjectAssociationRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.cicd.security.CredentialEncryptionService;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.domain.UserAccount;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/**
 * Manages authenticated connections to GitHub App, Jenkins, SonarQube Server,
 * and Docker/OCI registries, including private-host approval, credential encryption,
 * rotation, revocation, and health checks.
 */
@Service
public class ProviderConnectionService {
    private final CicdProperties properties;
    private final SonarQubeProjectAssociationRepository sonarProjects;
    private final ProviderConnectionRepository connections;
    private final CredentialEncryptionService encryption;
    private final OutboundConnectionGuard outboundGuard;
    private final GitHubApiClient gitHubApiClient;
    private final CicdAccessService access;
    private final CicdAuditService audit;

    public ProviderConnectionService(
            CicdProperties properties,
            SonarQubeProjectAssociationRepository sonarProjects,
            ProviderConnectionRepository connections,
            CredentialEncryptionService encryption,
            OutboundConnectionGuard outboundGuard,
            GitHubApiClient gitHubApiClient,
            CicdAccessService access,
            CicdAuditService audit) {
        this.properties = properties;
        this.sonarProjects = sonarProjects;
        this.connections = connections;
        this.encryption = encryption;
        this.outboundGuard = outboundGuard;
        this.gitHubApiClient = gitHubApiClient;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<ProviderConnection> listAll(ProviderType providerType) {
        if (providerType != null) {
            return connections.findAllByProviderTypeOrderByIdAsc(providerType);
        }
        return connections.findAllByOrderByIdAsc();
    }

    @Transactional(readOnly = true)
    public ProviderConnection getRequiredActive(Long connectionId, ProviderType expectedType) {
        ProviderConnection conn = connections.findById(connectionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Provider connection not found"));
        if (expectedType != null && conn.providerType != expectedType) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Connection is not of expected provider type " + expectedType);
        }
        if (conn.status != ConnectionStatus.ACTIVE || (conn.privateHost && !conn.hostApproved)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Provider connection is not ACTIVE (current status: " + conn.status + ")");
        }
        return conn;
    }

    @Transactional
    public ProviderConnection register(
            UserAccount actor,
            String name,
            ProviderType providerType,
            String baseUrl,
            String authType,
            String usernameOrAppId,
            String secretCredential,
            String webhookSecret,
            boolean privateHost) {
        access.requireAdmin(actor, "register external provider connections");
        if (connections.findByName(name.trim()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A connection with this name already exists");
        }

        // Validate destination syntax & metadata block; private hosts start unapproved until explicitly approved.
        URI validated = outboundGuard.validateDestination(baseUrl, privateHost);

        ProviderConnection conn = new ProviderConnection();
        conn.name = name.trim();
        conn.providerType = providerType;
        conn.baseUrl = validated.toString();
        conn.authType = authType.trim();
        conn.usernameOrAppId = usernameOrAppId == null ? null : usernameOrAppId.trim();
        conn.encryptedCredentials = encryption.encrypt(secretCredential);
        conn.encryptedWebhookSecret = encryption.encrypt(webhookSecret);
        conn.privateHost = privateHost || outboundGuard.isPrivateOrRestrictedDestination(validated.getHost());
        conn.hostApproved = !conn.privateHost;
        conn.status = conn.privateHost ? ConnectionStatus.PENDING_APPROVAL : ConnectionStatus.ACTIVE;
        conn.createdBy = actor;
        if (!conn.privateHost) {
            conn.approvedBy = actor;
            conn.approvedAt = LocalDateTime.now();
        }
        conn = connections.save(conn);

        audit.record("CICD_CONNECTION_REGISTERED", actor, "PROVIDER_CONNECTION", conn.id.toString(),
                Map.of("providerType", providerType.name(), "privateHost", conn.privateHost, "status", conn.status.name()));
        return conn;
    }

    @Transactional
    public ProviderConnection update(
            UserAccount actor,
            Long connectionId,
            String name,
            String baseUrl,
            String authType,
            String usernameOrAppId,
            Boolean privateHost) {
        access.requireAdmin(actor, "update external provider connections");
        ProviderConnection conn = forChange(connectionId);
        if (conn.registryKind != null && (authType != null || usernameOrAppId != null)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Register a new profile to change registry identity");
        }
        if (conn.providerType == ProviderType.DOCKER_REGISTRY) conn.registryGeneration++;
        if (name != null && !name.isBlank() && !name.trim().equals(conn.name)) {
            connections.findByName(name.trim()).ifPresent(existing -> {
                if (!existing.id.equals(conn.id)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "A connection with this name already exists");
                }
            });
            conn.name = name.trim();
        }
        if (baseUrl != null && !baseUrl.isBlank()) {
            boolean allowPrivate = privateHost != null ? privateHost : conn.hostApproved;
            URI validated = outboundGuard.validateDestination(baseUrl, allowPrivate);
            if (!validated.toString().equals(conn.baseUrl)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Register a new connection to change the destination of stored credentials");
            }
            boolean isPrivate = (privateHost != null && privateHost)
                    || outboundGuard.isPrivateOrRestrictedDestination(validated.getHost());
            if (isPrivate && !conn.hostApproved) {
                conn.privateHost = true;
                conn.status = ConnectionStatus.PENDING_APPROVAL;
            }
        }
        if (authType != null && !authType.isBlank()) {
            conn.authType = authType.trim();
        }
        if (usernameOrAppId != null) {
            conn.usernameOrAppId = usernameOrAppId.isBlank() ? null : usernameOrAppId.trim();
        }
        ProviderConnection saved = connections.save(conn);
        audit.record("CICD_CONNECTION_UPDATED", actor, "PROVIDER_CONNECTION", saved.id.toString(),
                Map.of("providerType", saved.providerType.name(), "status", saved.status.name()));
        return saved;
    }

    public com.neuroforge.nexus.cicd.api.CicdModels.TestConnectionResult testPreSave(
            UserAccount actor,
            ProviderType providerType,
            String baseUrl,
            String usernameOrAppId,
            String secretCredential,
            boolean privateHost) {
        access.requireAdmin(actor, "test external provider connections");
        URI validated = outboundGuard.validateDestination(baseUrl, privateHost);
        boolean isPrivate = outboundGuard.isPrivateOrRestrictedDestination(validated.getHost());
        if (isPrivate || privateHost) {
            return new com.neuroforge.nexus.cicd.api.CicdModels.TestConnectionResult(
                    false, "Register and approve private destinations before checking health");
        }
        try {
            if (providerType == ProviderType.GITHUB_APP) {
                if (usernameOrAppId == null || usernameOrAppId.isBlank()
                        || secretCredential == null || secretCredential.isBlank()) {
                    return new com.neuroforge.nexus.cicd.api.CicdModels.TestConnectionResult(
                            false, "GitHub App ID or private key is required");
                }
                String appJwt = gitHubApiClient.createAppJwt(usernameOrAppId.trim(), secretCredential);
                RestClient client = outboundGuard.buildSecureRestClient(validated.toString(), privateHost);
                client.get()
                        .uri("/app")
                        .header("Authorization", "Bearer " + appJwt)
                        .header("Accept", "application/vnd.github+json")
                        .retrieve()
                        .toBodilessEntity();
                return new com.neuroforge.nexus.cicd.api.CicdModels.TestConnectionResult(
                        true, "GitHub App endpoint reachable");
            }
            RestClient client = outboundGuard.buildSecureRestClient(validated.toString(), privateHost);
            if (providerType == ProviderType.SONARQUBE) {
                boolean valid = SonarQubeApiClient.authenticated(client, secretCredential);
                return new com.neuroforge.nexus.cicd.api.CicdModels.TestConnectionResult(
                        valid, valid ? "SonarQube authenticated" : "SonarQube rejected the token");
            }
            String path = switch (providerType) {
                case JENKINS -> "/api/json?tree=mode";
                case DOCKER_REGISTRY -> "/v2/";
                default -> "/";
            };
            client.get()
                    .uri(path)
                    .headers(h -> {
                        if (usernameOrAppId != null && !usernameOrAppId.isBlank()
                                && secretCredential != null && !secretCredential.isBlank()) {
                            h.setBasicAuth(usernameOrAppId.trim(), secretCredential);
                        } else if (secretCredential != null && !secretCredential.isBlank()) {
                            h.setBearerAuth(secretCredential);
                        }
                    })
                    .retrieve()
                    .toBodilessEntity();
            return new com.neuroforge.nexus.cicd.api.CicdModels.TestConnectionResult(
                    true, providerType.name() + " endpoint reachable");
        } catch (Exception ex) {
            return new com.neuroforge.nexus.cicd.api.CicdModels.TestConnectionResult(
                    false, "Connectivity check failed: " + ex.getClass().getSimpleName());
        }
    }

    @Transactional
    public ProviderConnection approve(UserAccount actor, Long connectionId, boolean approvePrivateHost) {
        access.requireAdmin(actor, "approve provider connections");
        ProviderConnection conn = forChange(connectionId);
        if (conn.status == ConnectionStatus.REVOKED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Connection revoked");
        }
        outboundGuard.validateDestination(conn.baseUrl, conn.privateHost && approvePrivateHost);
        if (conn.privateHost && !approvePrivateHost && !conn.hostApproved) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Private host connection requires explicit private-host approval");
        }
        if (conn.privateHost) {
            conn.hostApproved = true;
            conn.hostApprovedBy = actor;
            conn.hostApprovedAt = LocalDateTime.now();
        }
        conn.status = ConnectionStatus.ACTIVE;
        if (conn.providerType == ProviderType.DOCKER_REGISTRY) conn.registryGeneration++;
        conn.approvedBy = actor;
        conn.approvedAt = LocalDateTime.now();
        conn = connections.save(conn);

        if (conn.providerType == ProviderType.DOCKER_REGISTRY) {
            audit.record("REGISTRY_CONNECTION_APPROVED", actor, "PROVIDER_CONNECTION", conn.id.toString(),
                    Map.of("generation", conn.registryGeneration));
        }
        audit.record("CICD_CONNECTION_APPROVED", actor, "PROVIDER_CONNECTION", conn.id.toString(),
                Map.of("hostApproved", conn.hostApproved));
        return conn;
    }

    @Transactional
    public ProviderConnection rotateCredentials(
            UserAccount actor, Long connectionId, String newSecret, String newWebhookSecret) {
        access.requireAdmin(actor, "rotate provider credentials");
        ProviderConnection conn = forChange(connectionId);
        if (conn.providerType == ProviderType.DOCKER_REGISTRY) {
            if (conn.status == ConnectionStatus.REVOKED || newSecret == null || newSecret.isBlank()
                    || "ANONYMOUS".equals(conn.authType) || newSecret.length() > 16384) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Registry credential cannot be rotated");
            }
            conn.registryGeneration++;
            conn.registryCredentialGeneration++;
            conn.lastHealthStatus = HealthStatus.UNKNOWN;
            conn.lastHealthCheckedAt = null;
            conn.lastHealthMessage = null;
        }
        if (conn.providerType == ProviderType.SONARQUBE) {
            if (conn.status == ConnectionStatus.REVOKED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "SonarQube connection revoked");
            }
            if ((newSecret == null || newSecret.isBlank()) && (newWebhookSecret == null || newWebhookSecret.isBlank())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A replacement credential is required");
            }
            if (newSecret != null && !newSecret.isBlank()) {
                validateSonarAccount(conn, newSecret);
                conn.lastHealthStatus = HealthStatus.UNKNOWN;
                conn.lastHealthCheckedAt = null;
                conn.lastHealthMessage = null;
            }
        }
        if (newSecret != null && !newSecret.isBlank()) {
            conn.encryptedCredentials = encryption.encrypt(newSecret);
        }
        if (newWebhookSecret != null && !newWebhookSecret.isBlank()) {
            conn.encryptedWebhookSecret = encryption.encrypt(newWebhookSecret);
        }
        conn.credentialRotatedAt = LocalDateTime.now();
        conn = connections.save(conn);

        if (conn.providerType == ProviderType.DOCKER_REGISTRY) {
            audit.record("REGISTRY_CREDENTIAL_ROTATED", actor, "PROVIDER_CONNECTION", conn.id.toString(),
                    Map.of("generation", conn.registryGeneration));
        }
        audit.record("CICD_CONNECTION_CREDENTIAL_ROTATED", actor, "PROVIDER_CONNECTION", conn.id.toString(),
                Map.of("providerType", conn.providerType.name()));
        return conn;
    }

    @Transactional
    public ProviderConnection revoke(UserAccount actor, Long connectionId) {
        access.requireAdmin(actor, "revoke provider connections");
        ProviderConnection conn = forChange(connectionId);
        conn.status = ConnectionStatus.REVOKED;
        if (conn.providerType == ProviderType.DOCKER_REGISTRY) {
            conn.registryGeneration++;
            conn.registryCredentialGeneration++;
        }
        conn.encryptedCredentials = null;
        conn.encryptedWebhookSecret = null;
        conn = connections.save(conn);

        if (conn.providerType == ProviderType.DOCKER_REGISTRY) {
            audit.record("REGISTRY_CONNECTION_REVOKED", actor, "PROVIDER_CONNECTION", conn.id.toString(),
                    Map.of("generation", conn.registryGeneration));
        }
        audit.record("CICD_CONNECTION_REVOKED", actor, "PROVIDER_CONNECTION", conn.id.toString(),
                Map.of("providerType", conn.providerType.name()));
        return conn;
    }

    @Transactional
    public ProviderConnection checkHealth(UserAccount actor, Long connectionId) {
        ProviderConnection conn = forChange(connectionId);
        if (conn.providerType == ProviderType.DOCKER_REGISTRY) {
            access.requireAdmin(actor, "check registry health");
            if (conn.registryKind != null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Use registry profile probe");
            }
        }
        if (conn.status == ConnectionStatus.REVOKED) {
            conn.lastHealthStatus = HealthStatus.UNHEALTHY;
            conn.lastHealthMessage = "Connection has been revoked";
            conn.lastHealthCheckedAt = LocalDateTime.now();
            return connections.save(conn);
        }
        if (conn.privateHost && !conn.hostApproved) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Cannot probe private host before administrator approval");
        }
        try {
            String secret = encryption.decrypt(conn.encryptedCredentials);
            if (conn.providerType == ProviderType.GITHUB_APP) {
                if (conn.usernameOrAppId == null || conn.usernameOrAppId.isBlank()
                        || secret == null || secret.isBlank()) {
                    conn.lastHealthStatus = HealthStatus.UNHEALTHY;
                    conn.lastHealthMessage = "GitHub App ID or private key is not configured";
                    conn.lastHealthCheckedAt = LocalDateTime.now();
                    return connections.save(conn);
                }
                String appJwt;
                try {
                    appJwt = gitHubApiClient.createAppJwt(conn.usernameOrAppId.trim(), secret);
                } catch (IllegalStateException ex) {
                    conn.lastHealthStatus = HealthStatus.UNHEALTHY;
                    conn.lastHealthMessage = "Invalid GitHub App private key format";
                    conn.lastHealthCheckedAt = LocalDateTime.now();
                    return connections.save(conn);
                }
                RestClient client = outboundGuard.buildSecureRestClient(conn.baseUrl, conn.privateHost && conn.hostApproved);
                var response = client.get()
                        .uri("/app")
                        .header("Authorization", "Bearer " + appJwt)
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2022-11-28")
                        .retrieve()
                        .toBodilessEntity();
                conn.lastHealthStatus = response.getStatusCode().is2xxSuccessful() ? HealthStatus.HEALTHY : HealthStatus.UNHEALTHY;
                conn.lastHealthMessage = "GitHub App authenticated (HTTP " + response.getStatusCode().value() + ")";
                conn.lastHealthCheckedAt = LocalDateTime.now();
                return connections.save(conn);
            }
            if (conn.providerType == ProviderType.SONARQUBE) {
                try {
                    validateSonarAccount(conn, secret);
                    conn.lastHealthStatus = HealthStatus.HEALTHY;
                    conn.lastHealthMessage = "SonarQube account and linked projects validated";
                } catch (ResponseStatusException ex) {
                    conn.lastHealthStatus = HealthStatus.UNHEALTHY;
                    conn.lastHealthMessage = ex.getReason();
                }
                conn.lastHealthCheckedAt = LocalDateTime.now();
                return connections.save(conn);
            }
            RestClient client = outboundGuard.buildSecureRestClient(conn.baseUrl, conn.privateHost && conn.hostApproved);
            String probePath = switch (conn.providerType) {
                case GITHUB_APP, SONARQUBE -> throw new IllegalStateException("Provider requires its own health check");
                case JENKINS -> "/api/json";
                case DOCKER_REGISTRY -> "/v2/";
            };
            var requestSpec = client.get().uri(probePath);
            if (secret != null && !secret.isBlank()) {
                if (conn.providerType == ProviderType.JENKINS && conn.usernameOrAppId != null) {
                    requestSpec = requestSpec.headers(h -> h.setBasicAuth(conn.usernameOrAppId, secret));
                } else if (conn.providerType == ProviderType.DOCKER_REGISTRY) {
                    if (conn.usernameOrAppId == null || conn.usernameOrAppId.isBlank()) {
                        requestSpec = requestSpec.headers(h -> h.setBearerAuth(secret));
                    } else {
                        requestSpec = requestSpec.headers(h -> h.setBasicAuth(conn.usernameOrAppId, secret));
                    }
                }
            }
            var response = requestSpec.retrieve().toBodilessEntity();
            conn.lastHealthStatus = response.getStatusCode().is2xxSuccessful() ? HealthStatus.HEALTHY : HealthStatus.UNHEALTHY;
            conn.lastHealthMessage = "HTTP " + response.getStatusCode().value();
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            conn.lastHealthStatus = HealthStatus.UNHEALTHY;
            conn.lastHealthMessage = code == 401
                    ? "Authentication failed (HTTP 401): invalid credentials"
                    : code == 403
                            ? "Insufficient permissions or access denied (HTTP 403)"
                            : "HTTP " + code;
        } catch (Exception ex) {
            conn.lastHealthStatus = HealthStatus.UNHEALTHY;
            conn.lastHealthMessage = "Provider health check failed";
        }
        conn.lastHealthCheckedAt = LocalDateTime.now();
        return connections.save(conn);
    }

    private ProviderConnection forChange(Long id) {
        // Serialize SonarQube row updates so a concurrent health check cannot restore an older secret.
        connections.lockForChange(id, ProviderType.SONARQUBE);
        connections.lockForChange(id, ProviderType.DOCKER_REGISTRY);
        return connections.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Provider connection not found"));
    }

    private void validateSonarAccount(ProviderConnection conn, String candidate) {
        if (conn.status != ConnectionStatus.ACTIVE || (conn.privateHost && !conn.hostApproved)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Approve the SonarQube destination first");
        }
        var expected = properties.getSonarAccounts().get(conn.id);
        var keys = sonarProjects.findAllByConnectionIdAndStatus(conn.id, AssociationStatus.ACTIVE)
                .stream().map(association -> association.sonarProjectKey).distinct().toList();
        if (expected != null && (expected.login() == null || expected.login().isBlank()
                || expected.baseUrl() == null || !expected.baseUrl().replaceFirst("/$", "").equals(conn.baseUrl.replaceFirst("/$", ""))
                || expected.projectKey() == null || !keys.contains(expected.projectKey()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SonarQube destination or active project does not match policy");
        }
        RestClient client = outboundGuard.buildSecureRestClient(conn.baseUrl, conn.privateHost && conn.hostApproved);
        SonarQubeApiClient.validateAccess(client, candidate, expected == null ? null : expected.login(), keys);
    }

    public String decryptCredential(ProviderConnection conn) {
        return encryption.decrypt(conn.encryptedCredentials);
    }

    public String decryptWebhookSecret(ProviderConnection conn) {
        return encryption.decrypt(conn.encryptedWebhookSecret);
    }
}
