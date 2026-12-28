package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.ConnectionType;
import com.neuroforge.nexus.cicd.security.CredentialEncryptionService;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import java.net.URI;
import java.util.List;
import java.util.Map;
import javax.net.ssl.SSLContext;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/**
 * HTTP client for remote Docker Engine API (v1.43+).
 * Enforces OutboundConnectionGuard SSRF protection and connection-isolated mTLS;
 * never uses /var/run/docker.sock.
 */
@Component
public class DockerEngineClient {
    private final OutboundConnectionGuard outboundGuard;
    private final CredentialEncryptionService encryption;
    private final DockerEngineTlsMaterialBuilder tlsBuilder;

    public DockerEngineClient(
            OutboundConnectionGuard outboundGuard,
            CredentialEncryptionService encryption,
            DockerEngineTlsMaterialBuilder tlsBuilder) {
        this.outboundGuard = outboundGuard;
        this.encryption = encryption;
        this.tlsBuilder = tlsBuilder;
    }

    public Map<String, Object> getVersion(DockerEngineConnection conn) {
        return client(conn).get()
                .uri("/version")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> testEndpoint(
            String endpointUrl,
            boolean hostApproved,
            ConnectionType connectionType,
            boolean tlsEnabled,
            String caCertPem,
            String clientCertPem,
            String clientKeyPem) {
        SSLContext sslContext = resolveSslContextFromPlaintext(
                endpointUrl, connectionType, tlsEnabled, caCertPem, clientCertPem, clientKeyPem);
        RestClient client = outboundGuard.buildSecureRestClient(endpointUrl, hostApproved, sslContext);
        return client.get()
                .uri("/version")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public void validateTlsMaterial(
            String endpointUrl,
            ConnectionType connectionType,
            boolean tlsEnabled,
            String caCertPem,
            String clientCertPem,
            String clientKeyPem) {
        resolveSslContextFromPlaintext(endpointUrl, connectionType, tlsEnabled, caCertPem, clientCertPem, clientKeyPem);
    }

    public List<Map<String, Object>> listContainers(DockerEngineConnection conn, boolean all) {
        return client(conn).get()
                .uri("/containers/json?all={all}", all)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> inspectContainer(DockerEngineConnection conn, String containerId) {
        return client(conn).get()
                .uri("/containers/{id}/json", containerId)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public void startContainer(DockerEngineConnection conn, String containerId) {
        client(conn).post()
                .uri("/containers/{id}/start", containerId)
                .retrieve()
                .toBodilessEntity();
    }

    public void stopContainer(DockerEngineConnection conn, String containerId) {
        client(conn).post()
                .uri("/containers/{id}/stop", containerId)
                .retrieve()
                .toBodilessEntity();
    }

    public String getContainerLogs(DockerEngineConnection conn, String containerId, int tail) {
        String body = client(conn).get()
                .uri("/containers/{id}/logs?stdout=true&stderr=true&tail={tail}", containerId, tail)
                .retrieve()
                .body(String.class);
        return body != null ? body : "";
    }

    public List<Map<String, Object>> listImages(DockerEngineConnection conn) {
        return client(conn).get()
                .uri("/images/json")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public void pullImage(DockerEngineConnection conn, String fromImage, String tag) {
        client(conn).post()
                .uri("/images/create?fromImage={fromImage}&tag={tag}", fromImage, tag != null ? tag : "latest")
                .retrieve()
                .toBodilessEntity();
    }

    private RestClient client(DockerEngineConnection conn) {
        String caPem = decryptSafe(conn.encryptedCaCert);
        String clientCertPem = decryptSafe(conn.encryptedClientCert);
        String clientKeyPem = decryptSafe(conn.encryptedClientKey);
        SSLContext sslContext = resolveSslContextFromPlaintext(
                conn.endpointUrl, conn.connectionType, conn.tlsEnabled, caPem, clientCertPem, clientKeyPem);
        return outboundGuard.buildSecureRestClient(conn.endpointUrl, conn.hostApproved, sslContext);
    }

    private String decryptSafe(String encrypted) {
        if (encrypted == null || encrypted.isBlank()) {
            return null;
        }
        try {
            return encryption.decrypt(encrypted);
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Stored Docker Engine TLS credential could not be decrypted");
        }
    }

    private SSLContext resolveSslContextFromPlaintext(
            String endpointUrl,
            ConnectionType connectionType,
            boolean tlsEnabled,
            String caCertPem,
            String clientCertPem,
            String clientKeyPem) {
        ConnectionType effectiveType = connectionType != null ? connectionType : ConnectionType.REMOTE_TLS;
        boolean requiresTls = effectiveType == ConnectionType.REMOTE_TLS || tlsEnabled;
        if (!requiresTls) {
            return null;
        }

        URI uri = URI.create(endpointUrl.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "TLS-enabled Docker Engine connections must use HTTPS");
        }

        if (effectiveType == ConnectionType.REMOTE_TLS) {
            return tlsBuilder.buildMutualTlsContext(caCertPem, clientCertPem, clientKeyPem);
        }

        boolean hasClientCert = clientCertPem != null && !clientCertPem.isBlank();
        boolean hasClientKey = clientKeyPem != null && !clientKeyPem.isBlank();
        if (hasClientCert != hasClientKey) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Both client certificate and client private key must be provided together");
        }
        if (hasClientCert) {
            return tlsBuilder.buildMutualTlsContext(caCertPem, clientCertPem, clientKeyPem);
        }
        if (caCertPem != null && !caCertPem.isBlank()) {
            return tlsBuilder.buildTrustOnlyContext(caCertPem);
        }
        return null;
    }
}
