package com.neuroforge.keycloak.brevo;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.email.EmailException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrevoEmailSenderProviderTest {
    private static final String API_KEY = "local-test-api-key";
    private static final String RESET_LINK = "https://id.example.test/action?key=keycloak-token";

    private HttpServer server;
    private AtomicReference<String> requestBody;
    private AtomicReference<String> requestApiKey;
    private AtomicInteger responseStatus;
    private BrevoEmailSenderProvider provider;

    @BeforeEach
    void startStubServer() throws IOException {
        requestBody = new AtomicReference<>();
        requestApiKey = new AtomicReference<>();
        responseStatus = new AtomicInteger(202);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v3/smtp/email", exchange -> {
            requestApiKey.set(exchange.getRequestHeaders().getFirst("api-key"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            int status = responseStatus.get();
            if (status >= 400) {
                byte[] response = "sensitive-provider-response".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, response.length);
                exchange.getResponseBody().write(response);
            } else {
                exchange.sendResponseHeaders(status, -1);
            }
            exchange.close();
        });
        server.start();
        URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v3/smtp/email");
        provider = new BrevoEmailSenderProvider(HttpClient.newHttpClient(), endpoint,
                API_KEY, "noreply@example.test", "Neuroforge");
    }

    @AfterEach
    void stopStubServer() {
        server.stop(0);
    }

    @Test
    void sendsKeycloakGeneratedTextAndHtmlWithoutChangingActionLinks() throws Exception {
        String text = "Verify your account: " + RESET_LINK;
        String html = "<a href=\"" + RESET_LINK + "\">Verify</a>";

        provider.send(null, "employee@example.test", "Verify account", text, html);

        assertEquals(API_KEY, requestApiKey.get());
        assertTrue(requestBody.get().contains("\"sender\":{\"email\":\"noreply@example.test\",\"name\":\"Neuroforge\"}"));
        assertTrue(requestBody.get().contains("\"to\":[{\"email\":\"employee@example.test\"}]"));
        assertTrue(requestBody.get().contains("\"subject\":\"Verify account\""));
        assertTrue(requestBody.get().contains("\"textContent\":\"Verify your account: " + RESET_LINK + "\""));
        assertTrue(requestBody.get().contains("\"htmlContent\":\"<a href=\\\"" + RESET_LINK + "\\\">Verify</a>\""));
    }

    @Test
    void escapesJsonControlCharactersAndQuotes() throws Exception {
        provider.send(null, "employee@example.test", "Quote \" and newline",
                "first line\nsecond line", null);

        assertTrue(requestBody.get().contains("\"subject\":\"Quote \\\" and newline\""));
        assertTrue(requestBody.get().contains("\"textContent\":\"first line\\nsecond line\""));
        assertFalse(requestBody.get().contains("htmlContent"));
    }

    @Test
    void reportsProviderRejectionWithoutIncludingResponseOrMessageContent() {
        responseStatus.set(401);
        EmailException exception = assertThrows(EmailException.class,
                () -> provider.send(null, "employee@example.test", "Private subject",
                        "Private reset token", null));

        assertEquals("Brevo email request failed with HTTP status 401", exception.getMessage());
        assertFalse(exception.getMessage().contains(API_KEY));
        assertFalse(exception.getMessage().contains("Private reset token"));
        assertFalse(exception.getMessage().contains("sensitive-provider-response"));
    }

    @Test
    void rejectsMissingCredentialsWithoutSendingRequest() {
        BrevoEmailSenderProvider unconfigured = new BrevoEmailSenderProvider(
                HttpClient.newHttpClient(), URI.create("http://127.0.0.1:1"),
                "", "noreply@example.test", "Neuroforge");

        EmailException exception = assertThrows(EmailException.class,
                () -> unconfigured.send(null, "employee@example.test", "Subject", "body", null));

        assertEquals("Required email setting is missing: BREVO_API_KEY", exception.getMessage());
        assertTrue(requestBody.get() == null);
    }
}
