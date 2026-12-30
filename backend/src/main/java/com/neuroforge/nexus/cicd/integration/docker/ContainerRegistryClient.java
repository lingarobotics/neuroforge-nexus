package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * HTTP client for Docker Hub and OCI Distribution Specification v2 registries.
 * Direct Docker Engine lifecycle management is excluded from M3 platform scope.
 */
@Component
public class ContainerRegistryClient {
    static final String OCI_ACCEPT =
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
        if (conn.registryKind != null) {
            var inventory = inventory(conn);
            inventory.collect(null);
            return List.copyOf(inventory.repositories);
        }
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
        if (conn.registryKind != null) {
            var inventory = inventory(conn);
            inventory.collect(repositoryPath(repository));
            return List.copyOf(inventory.tags.keySet());
        }
        Map<String, Object> body = client(conn).get()
                .uri("/v2/" + repositoryPath(repository) + "/tags/list")
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (body != null && body.containsKey("tags") && body.get("tags") == null) return List.of();
        if (body == null || !(body.get("tags") instanceof List<?> tags)) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid registry response");
        }
        return tags.stream().map(String::valueOf).toList();
    }

    static String repositoryPath(String name) {
        if (name == null || name.length() > 255 || !name.matches("[a-z0-9]+(?:[._/-]+[a-z0-9]+)*")
                || name.contains("//") || name.contains("..") || name.contains("/.") || name.contains("./")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a registry-relative repository path");
        }
        return name;
    }

    public ManifestResult fetchManifest(ProviderConnection conn, String repository, String reference) {
        if (!reference.matches("[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,127}")) {
            ContainerArtifactService.validateImmutableDigest(reference);
        }
        if (conn.registryKind != null) {
            var verified = inventory(conn).fetch(repositoryPath(repository), reference);
            return new ManifestResult(verified.digest(), verified.mediaType(), verified.manifestBytes(), Map.of());
        }
        return client(conn).get()
                .uri("/v2/" + repositoryPath(repository) + "/manifests/" + reference)
                .header(HttpHeaders.ACCEPT, OCI_ACCEPT)
                .header(HttpHeaders.ACCEPT_ENCODING, "identity")
                .headers(h -> applyAuth(h, conn))
                .exchange((request, response) -> {
                    if (response.getStatusCode().value() != 200) {
                        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Registry manifest unavailable");
                    }
                    var headers = response.getHeaders();
                    if (headers.getOrEmpty("Docker-Content-Digest").size() > 1
                            || headers.getOrEmpty(HttpHeaders.CONTENT_TYPE).size() != 1
                            || headers.getOrEmpty(HttpHeaders.CONTENT_ENCODING).stream()
                                    .anyMatch(encoding -> !"identity".equalsIgnoreCase(encoding))) {
                        throw new IllegalArgumentException("Ambiguous registry representation");
                    }
                    return verifyManifest(reference, headers.getFirst(HttpHeaders.CONTENT_TYPE),
                            headers.getFirst("Docker-Content-Digest"), response.getBody().readNBytes(4194305));
                });
    }

    static ManifestResult verifyManifest(String reference, String type, String header, byte[] bytes) {
        String media = type == null ? "" : type.split(";", 2)[0].trim();
        if (bytes.length > 4194304 || !Set.of(OCI_ACCEPT.split(", ")).contains(media)) {
            throw new IllegalArgumentException("Unsupported manifest response");
        }
        String digest = manifestDigest(bytes);
        if ((reference.startsWith("sha256:") && !digest.equals(reference))
                || (header != null && !digest.equals(header))) {
            throw new IllegalArgumentException("Registry manifest digest mismatch");
        }
        tools.jackson.databind.JsonNode root;
        try {
            root = JsonMapper.builder().build().readTree(bytes);
        } catch (tools.jackson.core.JacksonException invalid) {
            throw new IllegalArgumentException("Invalid manifest document");
        }
        boolean index = media.contains("index") || media.contains("manifest.list");
        if (root == null || root.path("schemaVersion").asInt() != 2
                || (root.has("mediaType") && !media.equals(root.path("mediaType").asString()))
                || (index ? !root.path("manifests").isArray()
                          : !root.path("config").isObject() || !root.path("layers").isArray())) {
            throw new IllegalArgumentException("Invalid manifest representation");
        }
        return new ManifestResult(digest, media, (long) bytes.length, Map.of());
    }

    static String manifestDigest(byte[] bytes) {
        try {
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    OciInventory inventory(ProviderConnection conn) {
        var provider = conn.registryKind == null ? RegistryProvider.OCI_GENERIC : RegistryProvider.valueOf(conn.registryKind);
        String origin = conn.baseUrl.replaceFirst("/$", "");
        String method = conn.registryKind != null ? conn.authType : conn.encryptedCredentials == null
                ? "ANONYMOUS" : conn.usernameOrAppId == null || conn.usernameOrAppId.isBlank() ? "BEARER" : "BASIC";
        var session = new RegistrySession(outboundGuard, provider, origin, conn.privateHost && conn.hostApproved,
                method, conn.usernameOrAppId, connectionService.decryptCredential(conn));
        return new OciInventory(provider, session, origin, conn.registryNamespace);
    }

    private RestClient client(ProviderConnection conn) {
        connectionService.getRequiredActive(conn.id, com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType.DOCKER_REGISTRY);
        return outboundGuard.buildSecureRestClient(conn.baseUrl, conn.privateHost && conn.hostApproved);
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
