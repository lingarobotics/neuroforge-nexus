package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.ConnectionType;
import com.neuroforge.nexus.cicd.security.CredentialEncryptionService;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
        return listContainers(conn, "1.43", all);
    }

    public List<Map<String, Object>> listContainers(DockerEngineConnection conn, String apiVersion, boolean all) {
        String ver = validateApiVersion(apiVersion);
        return client(conn).get()
                .uri("/v" + ver + "/containers/json?all={all}", all)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public List<Map<String, Object>> listImages(DockerEngineConnection conn) {
        return listImages(conn, "1.43", false);
    }

    public List<Map<String, Object>> listImages(DockerEngineConnection conn, String apiVersion, boolean all) {
        String ver = validateApiVersion(apiVersion);
        return client(conn).get()
                .uri("/v" + ver + "/images/json?all={all}", all)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> getInfo(DockerEngineConnection conn, String apiVersion) {
        String ver = validateApiVersion(apiVersion);
        return client(conn).get()
                .uri("/v" + ver + "/info")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> inspectContainer(DockerEngineConnection conn, String apiVersion, String containerId) {
        String ver = validateApiVersion(apiVersion);
        String safeId = validateDockerId(containerId, "container");
        return client(conn).get()
                .uri("/v" + ver + "/containers/{id}/json", safeId)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> inspectImage(DockerEngineConnection conn, String apiVersion, String imageId) {
        String ver = validateApiVersion(apiVersion);
        String safeId = validateDockerId(imageId, "image");
        return client(conn).get()
                .uri("/v" + ver + "/images/{id}/json", safeId)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> containerStats(DockerEngineConnection conn, String apiVersion, String containerId) {
        String ver = validateApiVersion(apiVersion);
        String safeId = validateDockerId(containerId, "container");
        return client(conn).get()
                .uri("/v" + ver + "/containers/{id}/stats?stream=false&one-shot=true", safeId)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> systemDf(DockerEngineConnection conn, String apiVersion) {
        String ver = validateApiVersion(apiVersion);
        return client(conn).get()
                .uri("/v" + ver + "/system/df")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public List<Map<String, Object>> events(
            DockerEngineConnection conn, String apiVersion, Instant since, Instant until) {
        String ver = validateApiVersion(apiVersion);
        long s = since != null ? since.getEpochSecond() : Instant.now().minusSeconds(30).getEpochSecond();
        long u = until != null ? until.getEpochSecond() : Instant.now().getEpochSecond();
        String raw = client(conn).get()
                .uri("/v" + ver + "/events?since={since}&until={until}", s, u)
                .retrieve()
                .body(String.class);
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<Map<String, Object>> parsed = new ArrayList<>();
        tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
        for (String line : raw.split("\\r?\\n")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> item = mapper.readValue(line, Map.class);
                parsed.add(item);
                if (parsed.size() >= 256) {
                    break;
                }
            } catch (Exception ignored) {
                // Skip malformed NDJSON event line
            }
        }
        return parsed;
    }

    private static final Set<String> TESTED_API_VERSIONS = Set.of("1.43", "1.44", "1.45", "1.46", "1.47");

    static String negotiateApiVersion(String apiVersion, String minApiVersion) {
        int maxMinor = minor(apiVersion);
        int minMinor = minApiVersion != null ? minor(minApiVersion) : 43;
        for (int candidate = Math.min(maxMinor, 47); candidate >= Math.max(minMinor, 43); candidate--) {
            String ver = "1." + candidate;
            if (TESTED_API_VERSIONS.contains(ver)) {
                return ver;
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No mutually supported Docker API version (>= 1.43)");
    }

    private static String validateApiVersion(String apiVersion) {
        if (apiVersion == null || !TESTED_API_VERSIONS.contains(apiVersion)) {
            return "1.43";
        }
        return apiVersion;
    }

    private static String validateDockerId(String id, String kind) {
        if (id == null || id.isBlank() || !id.matches("(sha256:)?[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Docker " + kind + " identifier");
        }
        return id;
    }

    public void validateStored(DockerEngineConnection conn) {
        validateTlsMaterial(conn.endpointUrl, conn.connectionType, conn.tlsEnabled,
                decryptSafe(conn.encryptedCaCert), decryptSafe(conn.encryptedClientCert),
                decryptSafe(conn.encryptedClientKey));
    }

    static String compatibleVersion(Map<String, Object> version) {
        if (version == null || !(version.get("Version") instanceof String value) || value.isBlank()
                || !value.matches("[a-zA-Z0-9.+_-]{1,100}")
                || minor(version.get("ApiVersion")) < 43) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Engine API range is missing or unsupported");
        }
        String apiVersion = version.get("ApiVersion") instanceof String api ? api : null;
        String minApiVersion = version.get("MinAPIVersion") instanceof String minimum ? minimum : null;
        negotiateApiVersion(apiVersion, minApiVersion);
        return value;
    }

    private static int minor(Object version) {
        if (!(version instanceof String v) || !v.matches("1[.][0-9]{1,3}")) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid Docker API version");
        }
        return Integer.parseInt(v.substring(2));
    }

    private RestClient client(DockerEngineConnection conn) {
        String caPem = decryptSafe(conn.encryptedCaCert);
        String clientCertPem = decryptSafe(conn.encryptedClientCert);
        String clientKeyPem = decryptSafe(conn.encryptedClientKey);
        SSLContext sslContext = resolveSslContextFromPlaintext(
                conn.endpointUrl, conn.connectionType, conn.tlsEnabled, caPem, clientCertPem, clientKeyPem);
        return outboundGuard.pinnedClient(URI.create(conn.endpointUrl), conn.hostApproved, sslContext,
                conn.approvedDestination);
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
