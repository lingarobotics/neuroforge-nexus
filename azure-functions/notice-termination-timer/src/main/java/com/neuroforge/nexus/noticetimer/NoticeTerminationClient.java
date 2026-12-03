package com.neuroforge.nexus.noticetimer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

public final class NoticeTerminationClient {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient httpClient;
    private final URI tokenUri;
    private final URI terminationUri;
    private final String clientId;
    private final String clientSecret;

    public NoticeTerminationClient(
            HttpClient httpClient,
            URI tokenUri,
            URI terminationUri,
            String clientId,
            String clientSecret) {
        this.httpClient = Objects.requireNonNull(httpClient);
        this.tokenUri = Objects.requireNonNull(tokenUri);
        this.terminationUri = Objects.requireNonNull(terminationUri);
        this.clientId = requireValue(clientId, "Keycloak client ID");
        this.clientSecret = requireValue(clientSecret, "Keycloak client secret");
    }

    public void terminateDueNotices() {
        String accessToken = acquireAccessToken();
        HttpRequest request = HttpRequest.newBuilder(terminationUri)
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + accessToken)
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();

        HttpResponse<Void> response = send(request, HttpResponse.BodyHandlers.discarding(),
                "notice termination request");
        requireSuccess(response.statusCode(), "notice termination request");
    }

    private String acquireAccessToken() {
        String form = "grant_type=client_credentials"
                + "&client_id=" + formEncode(clientId)
                + "&client_secret=" + formEncode(clientSecret);
        HttpRequest request = HttpRequest.newBuilder(tokenUri)
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();

        HttpResponse<String> response = send(request, HttpResponse.BodyHandlers.ofString(),
                "Keycloak token request");
        requireSuccess(response.statusCode(), "Keycloak token request");

        try {
            JsonNode token = JSON.readTree(response.body()).get("access_token");
            if (token == null || !token.isTextual() || token.asText().isBlank()) {
                throw new IllegalStateException("Keycloak token response did not contain an access token");
            }
            return token.asText();
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof IllegalStateException stateException) {
                throw stateException;
            }
            throw new IllegalStateException("Could not read the Keycloak token response");
        }
    }

    private <T> HttpResponse<T> send(
            HttpRequest request,
            HttpResponse.BodyHandler<T> bodyHandler,
            String operation) {
        try {
            return httpClient.send(request, bodyHandler);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during " + operation);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed during " + operation);
        }
    }

    private static void requireSuccess(int statusCode, String operation) {
        if (statusCode < 200 || statusCode >= 300) {
            throw new IllegalStateException(
                    operation + " returned non-success HTTP status " + statusCode);
        }
    }

    private static String formEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String requireValue(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value;
    }
}
