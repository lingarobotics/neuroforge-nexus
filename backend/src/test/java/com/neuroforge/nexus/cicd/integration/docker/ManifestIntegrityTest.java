package com.neuroforge.nexus.cicd.integration.docker;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ManifestIntegrityTest {
    @Test void checksExactBytesForIndexesAndSingleManifests() throws Exception {
        for (boolean index : new boolean[]{true, false}) {
            String type = "application/vnd.oci.image." + (index ? "index" : "manifest") + ".v1+json";
            String payload = index ? """
                    {"schemaVersion": 2, "manifests": []}
                    """ : """
                    {"schemaVersion": 2, "config": {}, "layers": []}
                    """;
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            String digest = "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            assertEquals(digest, ContainerRegistryClient.verifyManifest(digest, type, digest, bytes).digest());
            assertThrows(IllegalArgumentException.class, () -> ContainerRegistryClient.verifyManifest(
                    digest, type, digest, payload.strip().getBytes(StandardCharsets.UTF_8)));
            assertThrows(IllegalArgumentException.class, () -> ContainerRegistryClient.verifyManifest(digest, type, "wrong", bytes));
            assertThrows(IllegalArgumentException.class, () -> ContainerRegistryClient.verifyManifest(digest, "text/html", digest, bytes));
        }
    }

    @Test void inventoryExcludesLabelsAndRejectsIncompatibleVersions() {
        assertFalse(DockerEngineService.image(Map.of("Labels", Map.of("hidden","secret"))).toString().contains("secret"));
        assertEquals("29.1", DockerEngineClient.compatibleVersion(Map.of(
                "Version", "29.1", "ApiVersion", "1.57", "MinAPIVersion", "1.40")));
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () ->
                DockerEngineClient.compatibleVersion(Map.of(
                        "Version","29.1", "ApiVersion","1.58", "MinAPIVersion","1.48")));
    }
}
