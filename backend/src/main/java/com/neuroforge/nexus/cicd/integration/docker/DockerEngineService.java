package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.HealthStatus;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.ConnectionType;
import com.neuroforge.nexus.cicd.repository.DockerEngineConnectionRepository;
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
import org.springframework.web.server.ResponseStatusException;

@Service
public class DockerEngineService {
    private final DockerEngineConnectionRepository connections;
    private final DockerEngineClient engineClient;
    private final CredentialEncryptionService encryption;
    private final OutboundConnectionGuard outboundGuard;
    private final CicdAccessService access;
    private final CicdAuditService audit;

    public DockerEngineService(
            DockerEngineConnectionRepository connections,
            DockerEngineClient engineClient,
            CredentialEncryptionService encryption,
            OutboundConnectionGuard outboundGuard,
            CicdAccessService access,
            CicdAuditService audit) {
        this.connections = connections;
        this.engineClient = engineClient;
        this.encryption = encryption;
        this.outboundGuard = outboundGuard;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<DockerEngineConnection> listConnections() {
        return connections.findAllByOrderByIdAsc();
    }

    @Transactional
    public DockerEngineConnection register(
            UserAccount actor,
            String name,
            String endpointUrl,
            ConnectionType connectionType,
            boolean tlsEnabled,
            String caCert,
            String clientCert,
            String clientKey,
            boolean privateHost) {
        access.requireAdmin(actor, "register Docker Engine connections");
        if (connections.findByName(name.trim()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A Docker Engine connection with this name already exists");
        }
        URI validated = outboundGuard.validateDestination(endpointUrl, privateHost);
        ConnectionType effectiveType = connectionType != null ? connectionType : ConnectionType.REMOTE_TLS;
        engineClient.validateTlsMaterial(
                validated.toString(), effectiveType, tlsEnabled, caCert, clientCert, clientKey);

        DockerEngineConnection conn = new DockerEngineConnection();
        conn.name = name.trim();
        conn.endpointUrl = validated.toString();
        conn.connectionType = effectiveType;
        conn.tlsEnabled = tlsEnabled;
        conn.encryptedCaCert = encryption.encrypt(caCert);
        conn.encryptedClientCert = encryption.encrypt(clientCert);
        conn.encryptedClientKey = encryption.encrypt(clientKey);
        conn.privateHost = privateHost || outboundGuard.isPrivateOrRestrictedDestination(validated.getHost());
        conn.hostApproved = !conn.privateHost;
        conn.status = conn.privateHost ? ConnectionStatus.PENDING_APPROVAL : ConnectionStatus.ACTIVE;
        conn.createdBy = actor;
        if (!conn.privateHost) {
            conn.hostApprovedBy = actor;
            conn.hostApprovedAt = LocalDateTime.now();
        }
        conn = connections.save(conn);
        audit.record("DOCKER_ENGINE_REGISTERED", actor, "DOCKER_ENGINE", conn.id.toString(),
                Map.of("connectionType", conn.connectionType.name(), "status", conn.status.name()));
        return conn;
    }

    public Map<String, Object> testPreSave(
            UserAccount actor,
            String endpointUrl,
            boolean privateHost,
            ConnectionType connectionType,
            boolean tlsEnabled,
            String caCert,
            String clientCert,
            String clientKey) {
        access.requireAdmin(actor, "test Docker Engine connections");
        URI validated = outboundGuard.validateDestination(endpointUrl, privateHost);
        if (outboundGuard.isPrivateOrRestrictedDestination(validated.getHost()) && !privateHost) {
            return Map.of("healthy", false, "message", "Private/internal host requires explicit privateHost approval");
        }
        try {
            Map<String, Object> version = engineClient.testEndpoint(
                    validated.toString(), privateHost, connectionType, tlsEnabled, caCert, clientCert, clientKey);
            String ver = version != null ? String.valueOf(version.getOrDefault("Version", "unknown")) : "unknown";
            return Map.of("healthy", true, "message", "Docker Engine reachable", "version", ver);
        } catch (ResponseStatusException ex) {
            return Map.of("healthy", false, "message", ex.getReason() != null ? ex.getReason() : "TLS validation failed");
        } catch (Exception ex) {
            return Map.of("healthy", false, "message", "Connectivity check failed: " + ex.getClass().getSimpleName());
        }
    }

    @Transactional
    public DockerEngineConnection checkHealth(UserAccount actor, Long connectionId) {
        DockerEngineConnection conn = getRequired(connectionId);
        if (conn.privateHost && !conn.hostApproved) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot probe private host before admin approval");
        }
        try {
            Map<String, Object> version = engineClient.getVersion(conn);
            conn.engineVersion = version != null ? String.valueOf(version.getOrDefault("Version", "")) : null;
            conn.lastHealthStatus = HealthStatus.HEALTHY;
            conn.lastHealthMessage = "Docker Engine reachable";
        } catch (Exception ex) {
            conn.lastHealthStatus = HealthStatus.UNHEALTHY;
            conn.lastHealthMessage = "Health check failed: " + ex.getClass().getSimpleName();
        }
        conn.lastHealthCheckedAt = LocalDateTime.now();
        return connections.save(conn);
    }

    @Transactional
    public DockerEngineConnection revoke(UserAccount actor, Long connectionId) {
        access.requireAdmin(actor, "revoke Docker Engine connections");
        DockerEngineConnection conn = getRequired(connectionId);
        conn.status = ConnectionStatus.REVOKED;
        conn = connections.save(conn);
        audit.record("DOCKER_ENGINE_REVOKED", actor, "DOCKER_ENGINE", conn.id.toString(), Map.of());
        return conn;
    }

    public List<Map<String, Object>> listContainers(Long connectionId, boolean all) {
        DockerEngineConnection conn = getRequiredActive(connectionId);
        return engineClient.listContainers(conn, all);
    }

    public Map<String, Object> inspectContainer(Long connectionId, String containerId) {
        DockerEngineConnection conn = getRequiredActive(connectionId);
        return engineClient.inspectContainer(conn, containerId);
    }

    public void startContainer(UserAccount actor, Long connectionId, String containerId) {
        access.requireAdmin(actor, "start Docker containers");
        DockerEngineConnection conn = getRequiredActive(connectionId);
        engineClient.startContainer(conn, containerId);
        audit.record("DOCKER_CONTAINER_STARTED", actor, "DOCKER_CONTAINER", containerId, Map.of("engineId", connectionId));
    }

    public void stopContainer(UserAccount actor, Long connectionId, String containerId) {
        access.requireAdmin(actor, "stop Docker containers");
        DockerEngineConnection conn = getRequiredActive(connectionId);
        engineClient.stopContainer(conn, containerId);
        audit.record("DOCKER_CONTAINER_STOPPED", actor, "DOCKER_CONTAINER", containerId, Map.of("engineId", connectionId));
    }

    public String getContainerLogs(Long connectionId, String containerId, int tail) {
        DockerEngineConnection conn = getRequiredActive(connectionId);
        return engineClient.getContainerLogs(conn, containerId, tail);
    }

    public List<Map<String, Object>> listImages(Long connectionId) {
        DockerEngineConnection conn = getRequiredActive(connectionId);
        return engineClient.listImages(conn);
    }

    public void pullImage(UserAccount actor, Long connectionId, String fromImage, String tag) {
        access.requireAdmin(actor, "pull Docker images");
        DockerEngineConnection conn = getRequiredActive(connectionId);
        engineClient.pullImage(conn, fromImage, tag);
        audit.record("DOCKER_IMAGE_PULLED", actor, "DOCKER_IMAGE", fromImage, Map.of("engineId", connectionId));
    }

    private DockerEngineConnection getRequired(Long id) {
        return connections.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Docker Engine connection not found"));
    }

    private DockerEngineConnection getRequiredActive(Long id) {
        DockerEngineConnection conn = getRequired(id);
        if (conn.status != ConnectionStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Docker Engine connection is not ACTIVE");
        }
        return conn;
    }
}
