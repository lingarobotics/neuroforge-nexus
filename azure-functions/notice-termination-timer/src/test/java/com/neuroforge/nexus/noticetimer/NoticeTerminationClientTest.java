package com.neuroforge.nexus.noticetimer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NoticeTerminationClientTest {
    private HttpServer server;
    private URI baseUri;

    @BeforeEach
    void startStubServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        baseUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stopStubServer() {
        server.stop(0);
    }

    @Test
    void getsClientCredentialsTokenAndPostsToProtectedEndpoint() {
        AtomicReference<String> tokenForm = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> method = new AtomicReference<>();
        server.createContext("/realms/test/protocol/openid-connect/token", exchange -> {
            tokenForm.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"access_token\":\"local-test-token\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/api/v1/internal/notices/terminate-due", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            method.set(exchange.getRequestMethod());
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });

        client().terminateDueNotices();

        assertTrue(tokenForm.get().contains("grant_type=client_credentials"));
        assertTrue(tokenForm.get().contains("client_id=scheduler"));
        assertTrue(tokenForm.get().contains("client_secret=s%26%2Bcret"));
        assertEquals("Bearer local-test-token", authorization.get());
        assertEquals("POST", method.get());
    }

    @Test
    void failsInvocationWhenBackendReturnsNon2xxWithoutExposingResponseBody() {
        server.createContext("/realms/test/protocol/openid-connect/token", exchange -> {
            byte[] body = "{\"access_token\":\"local-test-token\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/api/v1/internal/notices/terminate-due", exchange -> {
            byte[] body = "sensitive backend details".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(503, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });

        IllegalStateException failure = assertThrows(
                IllegalStateException.class, () -> client().terminateDueNotices());

        assertTrue(failure.getMessage().contains("503"));
        assertTrue(!failure.getMessage().contains("sensitive backend details"));
        assertTrue(!failure.getMessage().contains("local-test-token"));
    }

    @Test
    void failsInvocationWhenKeycloakReturnsNon2xx() {
        server.createContext("/realms/test/protocol/openid-connect/token", exchange -> {
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });

        IllegalStateException failure = assertThrows(
                IllegalStateException.class, () -> client().terminateDueNotices());

        assertTrue(failure.getMessage().contains("401"));
    }

    private NoticeTerminationClient client() {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
        return new NoticeTerminationClient(
                httpClient,
                baseUri.resolve("/realms/test/protocol/openid-connect/token"),
                baseUri.resolve("/api/v1/internal/notices/terminate-due"),
                "scheduler",
                "s&+cret");
    }
}
