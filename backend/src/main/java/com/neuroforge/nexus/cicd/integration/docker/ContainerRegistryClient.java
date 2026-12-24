package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * HTTP client for Docker Hub and OCI Distribution Specification v2 registries.
 * Direct Docker Engine lifecycle management is excluded from M3 platform scope.
 */
@Component
public class ContainerRegistryClient {
    private static final String OCI_ACCEPT =
            "application/vnd.oci.image.manifest.v1+json, "
                    + "application/vnd.docker.distribution.manifest.v2+json, "
                    + "application/vnd.oci.image.index.v1+json, "
                    + "application/vnd.docker.distribution.manifest.list.v2+json";

    private final OutboundConnectionGuard outboundGuard;
    private final ProviderConnectionService connectionService;

    public ContainerRegistryClient(
            OutboundConnectionGuard outboundGuard,
            ProviderConnectionService connectionService) {
        this.outboundGuard = outboundGuard;
        this.connectionService = connectionService;
    }

    @SuppressWarnings("unchecked")
    public List<String> listCatalogRepositories(ProviderConnection conn) {
        Map<String, Object> body = client(conn).get()
                .uri("/v2/_catalog?n=100")
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (body == null || !(body.get("repositories") instanceof List<?> repos)) {
            return List.of();
        }
        return repos.stream().map(String::valueOf).toList();
    }

    @SuppressWarnings("unchecked")
    public List<String> listTags(ProviderConnection conn, String repository) {
        Map<String, Object> body = client(conn).get()
                .uri("/v2/{repo}/tags/list", repository)
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (body == null || !(body.get("tags") instanceof List<?> tags)) {
            return List.of();
        }
        return tags.stream().map(String::valueOf).toList();
    }

    public ManifestResult fetchManifest(ProviderConnection conn, String repository, String reference) {
        ResponseEntity<Map<String, Object>> response = client(conn).get()
                .uri("/v2/{repo}/manifests/{ref}", repository, reference)
                .header(HttpHeaders.ACCEPT, OCI_ACCEPT)
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .toEntity(new ParameterizedTypeReference<>() {});
        String digest = response.getHeaders().getFirst("Docker-Content-Digest");
        String mediaType = response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
        Map<String, Object> body = response.getBody();
        Long sizeBytes = null;
        if (body != null && body.get("config") instanceof Map<?, ?> config && config.get("size") instanceof Number n) {
            sizeBytes = n.longValue();
        }
        return new ManifestResult(digest, mediaType, sizeBytes, body);
    }

    public boolean verifyDigestExists(ProviderConnection conn, String repository, String digest) {
        try {
            ResponseEntity<Void> response = client(conn).head()
                    .uri("/v2/{repo}/manifests/{digest}", repository, digest)
                    .header(HttpHeaders.ACCEPT, OCI_ACCEPT)
                    .headers(h -> applyAuth(h, conn))
                    .retrieve()
                    .toBodilessEntity();
            return response.getStatusCode().is2xxSuccessful();
        } catch (Exception ex) {
            return false;
        }
    }

    private RestClient client(ProviderConnection conn) {
        return outboundGuard.buildSecureRestClient(conn.baseUrl, conn.hostApproved);
    }

    private void applyAuth(HttpHeaders headers, ProviderConnection conn) {
        String secret = connectionService.decryptCredential(conn);
        if (conn.usernameOrAppId != null && !conn.usernameOrAppId.isBlank() && secret != null) {
            headers.setBasicAuth(conn.usernameOrAppId, secret);
        } else if (secret != null && !secret.isBlank()) {
            headers.setBearerAuth(secret);
        }
    }

    public record ManifestResult(
            String digest,
            String mediaType,
            Long sizeBytes,
            Map<String, Object> rawManifest) {
    }
}
