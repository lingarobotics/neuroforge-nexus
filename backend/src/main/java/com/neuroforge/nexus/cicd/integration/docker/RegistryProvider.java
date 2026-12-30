package com.neuroforge.nexus.cicd.integration.docker;

import java.net.URI;
import java.util.Locale;
import tools.jackson.databind.JsonNode;

/** Named directories are public-only. Never forward distribution credentials to a directory. */
enum RegistryProvider {
    OCI_GENERIC(null, null),
    DOCKER_HUB("registry-1.docker.io", "https://hub.docker.com"),
    GHCR("ghcr.io", "https://api.github.com"),
    QUAY("quay.io", "https://quay.io");

    final String host;
    final String directory;

    RegistryProvider(String host, String directory) {
        this.host = host;
        this.directory = directory;
    }

    void validate(URI origin, String namespace, String method) {
        // Plain HTTP is limited to explicitly addressed anonymous loopback registries.
        boolean localHttp = this == OCI_GENERIC && "ANONYMOUS".equals(method)
                && "http".equals(origin.getScheme()) && origin.getPort() > 0 && origin.getPort() <= 65535
                && ("localhost".equalsIgnoreCase(origin.getHost()) || "127.0.0.1".equals(origin.getHost())
                    || "[::1]".equals(origin.getHost()));
        if ((!localHttp && !"https".equals(origin.getScheme())) || origin.getHost() == null
                || !origin.getRawPath().isEmpty() || origin.getRawUserInfo() != null
                || origin.getRawQuery() != null || origin.getRawFragment() != null
                || host != null && !host.equalsIgnoreCase(origin.getRawAuthority())
                || namespace != null && !namespace.matches("[a-z0-9][a-z0-9_-]{0,99}")) {
            throw new RegistryFailure("INVALID_PROFILE");
        }
    }

    String identity(URI origin) {
        return this == DOCKER_HUB ? "docker.io" : origin.getRawAuthority().toLowerCase(Locale.ROOT);
    }

    String catalog(String namespace) {
        if (this != OCI_GENERIC && namespace == null) throw new RegistryFailure("NAMESPACE_REQUIRED");
        return switch (this) {
            case OCI_GENERIC -> "/v2/_catalog?n=50";
            case DOCKER_HUB -> "/v2/namespaces/" + namespace + "/repositories?page_size=50";
            case GHCR -> "/orgs/" + namespace + "/packages?package_type=container&per_page=50";
            case QUAY -> "/api/v1/repository?namespace=" + namespace + "&public=true";
        };
    }

    JsonNode rows(JsonNode body) {
        return switch (this) {
            case OCI_GENERIC, QUAY -> body.path("repositories");
            case DOCKER_HUB -> body.path("results");
            case GHCR -> body;
        };
    }

    boolean permitsRealm(URI origin, URI realm) {
        return "https".equals(realm.getScheme()) && realm.getRawAuthority() != null
                && realm.getRawUserInfo() == null && realm.getRawQuery() == null && realm.getRawFragment() == null
                && realm.getRawPath().matches("/[A-Za-z0-9_/-]+")
                && (origin.getRawAuthority().equalsIgnoreCase(realm.getRawAuthority())
                    || this == DOCKER_HUB && "https://auth.docker.io/token".equals(realm.toString()));
    }
}
