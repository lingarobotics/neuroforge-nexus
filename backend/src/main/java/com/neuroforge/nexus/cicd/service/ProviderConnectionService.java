package com.neuroforge.nexus.cicd.service;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.HealthStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.integration.github.GitHubApiClient;
import com.neuroforge.nexus.cicd.repository.ProviderConnectionRepository;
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
    private final ProviderConnectionRepository connections;
    private final CredentialEncryptionService encryption;
    private final OutboundConnectionGuard outboundGuard;
    private final GitHubApiClient gitHubApiClient;
    private final CicdAccessService access;
    private final CicdAuditService audit;

    public ProviderConnectionService(
            ProviderConnectionRepository connections,
            CredentialEncryptionService encryption,
            OutboundConnectionGuard outboundGuard,
            GitHubApiClient gitHubApiClient,
            CicdAccessService access,
            CicdAuditService audit) {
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
        if (conn.status != ConnectionStatus.ACTIVE) {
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
    public ProviderConnection approve(UserAccount actor, Long connectionId, boolean approvePrivateHost) {
        access.requireAdmin(actor, "approve provider connections");
        ProviderConnection conn = connections.findById(connectionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Provider connection not found"));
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
        conn.approvedBy = actor;
        conn.approvedAt = LocalDateTime.now();
        conn = connections.save(conn);

        audit.record("CICD_CONNECTION_APPROVED", actor, "PROVIDER_CONNECTION", conn.id.toString(),
                Map.of("hostApproved", conn.hostApproved));
        return conn;
    }

    @Transactional
    public ProviderConnection rotateCredentials(
            UserAccount actor, Long connectionId, String newSecret, String newWebhookSecret) {
        access.requireAdmin(actor, "rotate provider credentials");
        ProviderConnection conn = connections.findById(connectionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Provider connection not found"));
        if (newSecret != null && !newSecret.isBlank()) {
            conn.encryptedCredentials = encryption.encrypt(newSecret);
        }
        if (newWebhookSecret != null && !newWebhookSecret.isBlank()) {
            conn.encryptedWebhookSecret = encryption.encrypt(newWebhookSecret);
        }
        conn.credentialRotatedAt = LocalDateTime.now();
        conn = connections.save(conn);

        audit.record("CICD_CONNECTION_CREDENTIAL_ROTATED", actor, "PROVIDER_CONNECTION", conn.id.toString(),
                Map.of("providerType", conn.providerType.name()));
        return conn;
    }

    @Transactional
    public ProviderConnection revoke(UserAccount actor, Long connectionId) {
        access.requireAdmin(actor, "revoke provider connections");
        ProviderConnection conn = connections.findById(connectionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Provider connection not found"));
        conn.status = ConnectionStatus.REVOKED;
        conn.encryptedCredentials = null;
        conn.encryptedWebhookSecret = null;
        conn = connections.save(conn);

        audit.record("CICD_CONNECTION_REVOKED", actor, "PROVIDER_CONNECTION", conn.id.toString(),
                Map.of("providerType", conn.providerType.name()));
        return conn;
    }

    @Transactional
    public ProviderConnection checkHealth(UserAccount actor, Long connectionId) {
        ProviderConnection conn = connections.findById(connectionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Provider connection not found"));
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
                RestClient client = outboundGuard.buildSecureRestClient(conn.baseUrl, conn.hostApproved);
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
            RestClient client = outboundGuard.buildSecureRestClient(conn.baseUrl, conn.hostApproved);
            String probePath = switch (conn.providerType) {
                case GITHUB_APP -> "/app";
                case JENKINS -> "/api/json";
                case SONARQUBE -> "/api/system/status";
                case DOCKER_REGISTRY -> "/v2/";
            };
            var requestSpec = client.get().uri(probePath);
            if (secret != null && !secret.isBlank()) {
                if (conn.providerType == ProviderType.SONARQUBE) {
                    requestSpec = requestSpec.headers(h -> h.setBasicAuth(secret, ""));
                } else if (conn.providerType == ProviderType.JENKINS && conn.usernameOrAppId != null) {
                    requestSpec = requestSpec.headers(h -> h.setBasicAuth(conn.usernameOrAppId, secret));
                } else if (conn.providerType == ProviderType.DOCKER_REGISTRY && conn.usernameOrAppId != null) {
                    requestSpec = requestSpec.headers(h -> h.setBasicAuth(conn.usernameOrAppId, secret));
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
            conn.lastHealthMessage = ex.getMessage() == null ? "Health check failed" : ex.getMessage();
        }
        conn.lastHealthCheckedAt = LocalDateTime.now();
        return connections.save(conn);
    }

    public String decryptCredential(ProviderConnection conn) {
        return encryption.decrypt(conn.encryptedCredentials);
    }

    public String decryptWebhookSecret(ProviderConnection conn) {
        return encryption.decrypt(conn.encryptedWebhookSecret);
    }
}
