package com.neuroforge.nexus.service;

import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

@Component
public class KeycloakAdminClient {
    private final RestClient restClient;
    private final String realm;
    private final String clientId;
    private final String clientSecret;
    private final String issuerUri;

    public KeycloakAdminClient(
            RestClient.Builder builder,
            @Value("${keycloak.admin.base-url}") String baseUrl,
            @Value("${keycloak.realm}") String realm,
            @Value("${keycloak.admin.client-id}") String clientId,
            @Value("${keycloak.admin.client-secret:}") String clientSecret,
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuerUri) {
        this.restClient = builder.baseUrl(baseUrl).build();
        this.realm = realm;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.issuerUri = issuerUri;
    }

    public String createUser(String name, String email) {
        String token = adminToken();
        String firstName = name.trim();
        int separator = firstName.indexOf(' ');
        Map<String, Object> user = Map.of(
                "username", email,
                "email", email,
                "emailVerified", false,
                "enabled", true,
                "firstName", separator < 0 ? firstName : firstName.substring(0, separator),
                "lastName", separator < 0 ? "" : firstName.substring(separator + 1),
                "requiredActions", List.of("VERIFY_EMAIL", "UPDATE_PASSWORD"));
        URI location = restClient.post()
                .uri("/admin/realms/{realm}/users", realm)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(user)
                .retrieve()
                .toBodilessEntity()
                .getHeaders()
                .getLocation();
        if (location == null || location.getPath().isBlank()) {
            throw new IllegalStateException("Keycloak did not return the provisioned user's identifier");
        }
        return location.getPath().substring(location.getPath().lastIndexOf('/') + 1);
    }

    public void deactivateUser(String subject) {
        String token = adminToken();
        restClient.put()
                .uri("/admin/realms/{realm}/users/{subject}", realm, subject)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("enabled", false))
                .retrieve()
                .toBodilessEntity();
    }

    public void deleteUser(String subject) {
        String token = adminToken();
        restClient.delete()
                .uri("/admin/realms/{realm}/users/{subject}", realm, subject)
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .toBodilessEntity();
    }

    private String adminToken() {
        if (clientSecret.isBlank()) {
            throw new IllegalStateException("KEYCLOAK_ADMIN_CLIENT_SECRET must be configured for identity provisioning");
        }
        LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        Map<?, ?> token = RestClient.create()
                .post()
                .uri(URI.create(issuerUri + "/protocol/openid-connect/token"))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(Map.class);
        if (token == null || !(token.get("access_token") instanceof String accessToken)) {
            throw new IllegalStateException("Keycloak did not issue a service-account token");
        }
        return accessToken;
    }
}
