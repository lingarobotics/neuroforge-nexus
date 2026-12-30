package com.neuroforge.nexus.cicd.integration.docker;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.integration.sonarqube.SonarQubeApiClient;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class ProviderTransportTest {
    @Test void guardedTransportPreservesManifestBytesAndRejectsRedirects() throws Exception {
        var guard = new OutboundConnectionGuard(new CicdProperties());
        var providers = mock(ProviderConnectionService.class);
        var conn = new ProviderConnection();
        conn.id = 1L;
        conn.privateHost = conn.hostApproved = true;
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new AtomicInteger();
        var payload = """
                { "schemaVersion": 2, "manifests": [] }
                """.getBytes(StandardCharsets.UTF_8);
        var digest = "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
        String path = "/v2/team/app/manifests/" + digest;
        server.createContext("/", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                String resource = exchange.getRequestURI().toString();
                var headers = exchange.getResponseHeaders();
                byte[] bytes;
                if (path.equals(resource) && "identity".equals(exchange.getRequestHeaders().getFirst("Accept-Encoding"))) {
                    headers.add("Docker-Content-Digest", digest);
                    headers.add("Content-Type", "application/vnd.oci.image.index.v1+json");
                    bytes = payload;
                } else if (resource.equals("/api/qualitygates/project_status?analysisId=analysis42")) {
                    headers.add("Content-Type", "application/json");
                    bytes = "{\"projectStatus\":{\"status\":\"OK\"}}".getBytes(StandardCharsets.UTF_8);
                } else {
                    headers.add("Location", path);
                    exchange.sendResponseHeaders(302, -1);
                    return;
                }
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            conn.baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            var registry = new ContainerRegistryClient(guard, providers);
            assertEquals(digest, registry.fetchManifest(conn, "team/app", digest).digest());
            assertThrows(ResponseStatusException.class, () -> registry.fetchManifest(conn, "team/app", "moved"));
            when(providers.getRequiredActive(conn.id, com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType.SONARQUBE))
                    .thenReturn(conn);
            when(providers.decryptCredential(conn)).thenReturn("fixture");
            var sonar = new SonarQubeApiClient(guard, providers);
            assertTrue(sonar.getQualityGateByAnalysisId(conn, "analysis42").containsKey("projectStatus"));
            conn.privateHost = false;
            assertThrows(ResponseStatusException.class, () -> registry.fetchManifest(conn, "team/app", digest));
            assertEquals(3, calls.get());
        } finally {
            server.stop(0);
        }
    }
}
