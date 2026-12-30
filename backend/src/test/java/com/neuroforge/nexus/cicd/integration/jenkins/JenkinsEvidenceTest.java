package com.neuroforge.nexus.cicd.integration.jenkins;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

class JenkinsEvidenceTest {
    @Test
    void guardedRequestsAuthenticateAndUseTheStandaloneArchiveLayout() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var status = new AtomicInteger(200);
        String job = "NeuroForge-Code-Analysis";
        String prefix = "/jenkins/job/" + job + "/6/";
        String auth = "Basic " + HttpHeaders.encodeBasicAuth("fixture", "test", null);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            int code = path.equals(prefix + "api/json") ? 200
                    : path.equals(prefix + "artifact/backend/sonar.json") ? status.get()
                    : path.equals("/jenkins/job/CI/6/artifact/oci.json") ? 200 : 404;
            if (!auth.equals(exchange.getRequestHeaders().getFirst("Authorization"))) code = 401;
            if (code == 302) exchange.getResponseHeaders().set("Location", prefix + "api/json");
            byte[] body = "{\"queueId\":16}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(code, body.length);
            try (var stream = exchange.getResponseBody()) { stream.write(body); }
        });
        server.start();
        try {
            var conn = new ProviderConnection();
            conn.baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/jenkins";
            conn.privateHost = conn.hostApproved = true;
            conn.usernameOrAppId = "fixture";
            var credentials = mock(ProviderConnectionService.class);
            when(credentials.decryptCredential(conn)).thenReturn("test");
            var client = new JenkinsApiClient(new OutboundConnectionGuard(new CicdProperties()), credentials);
            assertEquals("16", client.getBuildStatus(conn, job, 6).get("queueId").toString());
            assertArrayEquals("{\"queueId\":16}".getBytes(StandardCharsets.UTF_8),
                    client.executionArtifact(conn, job, 6, "sonar"));
            assertTrue(client.executionArtifact(conn, "CI", 6, "oci").length > 0);
            for (int code : new int[]{302, 401, 403, 404, 429, 503}) {
                status.set(code);
                var error = assertThrows(JenkinsApiClient.ArtifactHttpException.class,
                        () -> client.executionArtifact(conn, job, 6, "sonar"));
                assertEquals(code, error.status);
                assertEquals(code != 429 && code != 503, error.permanent());
            }
        } finally {
            server.stop(0);
        }
    }
}
