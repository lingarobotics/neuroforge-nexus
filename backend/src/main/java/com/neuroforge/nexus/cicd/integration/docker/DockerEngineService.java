package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.HealthStatus;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.ConnectionType;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.EndpointKind;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.EnvironmentClass;
import com.neuroforge.nexus.cicd.repository.DockerEngineConnectionRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.cicd.security.CredentialEncryptionService;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.domain.UserAccount;
import java.net.URI;
import java.time.Instant;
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
        return register(actor, name, endpointUrl, connectionType, tlsEnabled, caCert, clientCert, clientKey,
                privateHost, null, null);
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
            boolean privateHost,
            EnvironmentClass environmentClass,
            EndpointKind endpointKind) {
        access.requireAdmin(actor, "register Docker Engine connections");
        if (connections.findByName(name.trim()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A Docker Engine connection with this name already exists");
        }
        URI validated = secureEndpoint(endpointUrl, connectionType, tlsEnabled);
        ConnectionType effectiveType = connectionType != null ? connectionType : ConnectionType.REMOTE_TLS;
        engineClient.validateTlsMaterial(
                validated.toString(), effectiveType, tlsEnabled, caCert, clientCert, clientKey);

        DockerEngineConnection conn = new DockerEngineConnection();
        conn.name = name.trim();
        conn.endpointUrl = validated.toString();
        conn.connectionType = effectiveType;
        conn.tlsEnabled = tlsEnabled;
        conn.environmentClass = environmentClass != null ? environmentClass : EnvironmentClass.OTHER;
        conn.endpointKind = endpointKind != null ? endpointKind : EndpointKind.REMOTE_ENGINE;
        conn.encryptedCaCert = encryption.encrypt(caCert);
        conn.encryptedClientCert = encryption.encrypt(clientCert);
        conn.encryptedClientKey = encryption.encrypt(clientKey);
        conn.privateHost = privateHost || outboundGuard.isPrivateOrRestrictedDestination(validated.getHost());
        conn.hostApproved = false;
        conn.status = ConnectionStatus.PENDING_APPROVAL;
        conn.createdBy = actor;
        conn = connections.save(conn);
        audit.record("DOCKER_ENGINE_REGISTERED", actor, "DOCKER_ENGINE", conn.id.toString(),
                Map.of("connectionType", conn.connectionType.name(),
                        "endpointKind", conn.endpointKind.name(),
                        "status", conn.status.name()));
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
        URI validated = secureEndpoint(endpointUrl, connectionType, tlsEnabled);
        if (privateHost || outboundGuard.isPrivateOrRestrictedDestination(validated.getHost())) {
            return Map.of("healthy", false, "message", "Private/internal host requires explicit privateHost approval");
        }
        try {
            Map<String, Object> version = engineClient.testEndpoint(
                    validated.toString(), false, connectionType, tlsEnabled, caCert, clientCert, clientKey);
            String ver = DockerEngineClient.compatibleVersion(version);
            return Map.of("healthy", true, "message", "Docker Engine reachable", "version", ver);
        } catch (ResponseStatusException ex) {
            return Map.of("healthy", false, "message", ex.getReason() != null ? ex.getReason() : "TLS validation failed");
        } catch (Exception ex) {
            return Map.of("healthy", false, "message", "Connectivity check failed: " + ex.getClass().getSimpleName());
        }
    }

    private URI secureEndpoint(String url, ConnectionType type, boolean tls) {
        URI uri = outboundGuard.validateDestination(url, true).normalize();
        if (!tls || type != ConnectionType.REMOTE_TLS || !"https".equalsIgnoreCase(uri.getScheme())
                || !(uri.getPath().isEmpty() || uri.getPath().equals("/"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a remote HTTPS Engine origin with mTLS");
        }
        outboundGuard.destinationIdentity(uri);
        return uri;
    }

    @Transactional
    public DockerEngineConnection approve(UserAccount actor, Long id) {
        access.requireAdmin(actor, "approve Docker Engine connections");
        if (actor.employmentStatus != com.neuroforge.nexus.domain.EmploymentStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Active administrator required");
        }
        DockerEngineConnection conn = getRequired(id);
        boolean legacy = conn.status == ConnectionStatus.ACTIVE && conn.approvedDestination == null;
        if (!legacy && conn.status != ConnectionStatus.PENDING_APPROVAL) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending engines can be approved");
        }
        URI uri = secureEndpoint(conn.endpointUrl, conn.connectionType, conn.tlsEnabled);
        engineClient.validateStored(conn);
        conn.approvedDestination = outboundGuard.destinationIdentity(uri);
        conn.hostApproved = true;
        conn.hostApprovedBy = actor;
        conn.hostApprovedAt = LocalDateTime.now();
        conn.status = ConnectionStatus.ACTIVE;
        audit.record("DOCKER_ENGINE_APPROVED", actor, "DOCKER_ENGINE", id.toString(),
                Map.of("privateHost", conn.privateHost));
        return connections.save(conn);
    }

    @Transactional
    public DockerEngineConnection checkHealth(UserAccount actor, Long connectionId) {
        access.requireAdmin(actor, "test Docker Engine connections");
        DockerEngineConnection conn = getRequiredActive(connectionId);
        try {
            Map<String, Object> version = engineClient.getVersion(conn);
            conn.engineVersion = DockerEngineClient.compatibleVersion(version);
            if (version.get("ApiVersion") instanceof String av) {
                conn.apiVersion = av;
            }
            if (version.get("MinAPIVersion") instanceof String mav) {
                conn.minimumApiVersion = mav;
            }
            if (conn.apiVersion != null) {
                conn.negotiatedApiVersion = DockerEngineClient.negotiateApiVersion(conn.apiVersion, conn.minimumApiVersion);
            }
            if (version.get("Os") instanceof String os) {
                conn.operatingSystem = os;
            }
            if (version.get("Arch") instanceof String arch) {
                conn.architecture = arch;
            }
            conn.lastHealthStatus = HealthStatus.HEALTHY;
            conn.lastHealthMessage = "Docker Engine reachable";
            conn.lastSuccessfulHealthAt = Instant.now();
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
        conn.hostApproved = false;
        conn.approvedDestination = null;
        conn.encryptedCaCert = conn.encryptedClientCert = conn.encryptedClientKey = null;
        conn = connections.save(conn);
        audit.record("DOCKER_ENGINE_REVOKED", actor, "DOCKER_ENGINE", conn.id.toString(), Map.of());
        return conn;
    }

    public record ContainerSummary(String id, String image, String state) {}
    public record ImageSummary(String id, List<String> tags, List<String> repoDigests, Long size, Long created) {}

    static ImageSummary image(Map<String, Object> raw) {
        return new ImageSummary((String) raw.get("Id"), strings(raw.get("RepoTags")), strings(raw.get("RepoDigests")),
                raw.get("Size") instanceof Number n ? n.longValue() : null,
                raw.get("Created") instanceof Number n ? n.longValue() : null);
    }

    private static List<String> strings(Object value) {
        return value instanceof List<?> list ? list.stream().filter(String.class::isInstance)
                .map(String.class::cast).limit(100).toList() : List.of();
    }

    @Transactional
    public List<ContainerSummary> listContainers(Long id, boolean all) {
        var conn = getRequiredActive(id);
        DockerEngineClient.compatibleVersion(engineClient.getVersion(conn));
        return engineClient.listContainers(conn, all).stream().map(c -> new ContainerSummary(
                (String) c.get("Id"), (String) c.get("Image"), (String) c.get("State"))).toList();
    }

    @Transactional
    public List<ImageSummary> listImages(Long id) {
        var conn = getRequiredActive(id);
        DockerEngineClient.compatibleVersion(engineClient.getVersion(conn));
        return engineClient.listImages(conn).stream().map(DockerEngineService::image).toList();
    }

    private DockerEngineConnection getRequired(Long id) {
        return connections.lockById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Docker Engine connection not found"));
    }

    private DockerEngineConnection getRequiredActive(Long id) {
        DockerEngineConnection conn = getRequired(id);
        if (conn.status != ConnectionStatus.ACTIVE || !conn.hostApproved || conn.approvedDestination == null
                || !conn.tlsEnabled || conn.connectionType != ConnectionType.REMOTE_TLS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Docker Engine connection is not ACTIVE");
        }
        return conn;
    }
}
