package com.neuroforge.nexus.service;

import com.neuroforge.nexus.util.TrailingSlash;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Component
public class KeycloakAdminClient {
    private final RestClient restClient;
    private final String realm;
    private final String clientId;
    private final String clientSecret;
    private String cachedAccessToken;
    private Instant cachedTokenExpiresAt = Instant.EPOCH;

    public KeycloakAdminClient(
            RestClient.Builder builder,
            @Value("${keycloak.admin.base-url}") String baseUrl,
            @Value("${keycloak.realm}") String realm,
            @Value("${keycloak.admin.client-id}") String clientId,
            @Value("${keycloak.admin.client-secret:}") String clientSecret) {
        this.restClient = builder.baseUrl(TrailingSlash.remove(baseUrl)).build();
        this.realm = realm;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    public String createUser(String name, String email) {
        return createUser(name, email, email, false, List.of(), Map.of());
    }

    public String createTransferUser(String name, String email, long transferRequestId) {
        return createUser(
                name,
                email,
                email,
                false,
                List.of("UPDATE_PASSWORD"),
                Map.of("neuroforgeAdminTransferRequestId", List.of(Long.toString(transferRequestId))));
    }

    public String createUser(String name, String email, String username) {
        return createUser(name, email, username, false, List.of(), Map.of());
    }

    public record ProvisionedAdmin(String subject, String displayName, boolean adoptedExistingIdentity) {}

    public ProvisionedAdmin provisionOrAdoptInitialAdmin(String email, String name, String expectedSubject) {
        String token = adminToken();
        if (expectedSubject != null && !expectedSubject.isBlank()) {
            Map<?, ?> existingUser = restClient.get()
                    .uri("/admin/realms/{realm}/users/{subject}", realm, expectedSubject)
                    .header("Authorization", "Bearer " + token)
                    .retrieve()
                    .body(Map.class);
            if (existingUser == null || !expectedSubject.equals(existingUser.get("id"))) {
                throw new IllegalStateException(
                        "The approved existing initial administrator identity was not found");
            }
            if (!(existingUser.get("email") instanceof String existingEmail)
                    || !email.equalsIgnoreCase(existingEmail.trim())
                    || !Boolean.TRUE.equals(existingUser.get("enabled"))
                    || !(existingUser.get("username") instanceof String username)
                    || username.isBlank()) {
                throw new IllegalStateException(
                        "The approved existing initial administrator identity failed profile validation");
            }
            List<String> existingActions = userRequiredActions(existingUser.get("requiredActions"));
            List<String> retainedActions = existingActions.stream()
                    .filter(action -> !action.equals("VERIFY_EMAIL") && !action.equals("UPDATE_PASSWORD"))
                    .toList();
            boolean needsEmailVerified = !Boolean.TRUE.equals(existingUser.get("emailVerified"));
            boolean needsActionCleanup = retainedActions.size() != existingActions.size();
            if (needsEmailVerified || needsActionCleanup) {
                Map<String, Object> update = new LinkedHashMap<>();
                for (String field : List.of("username", "email", "firstName", "lastName", "enabled")) {
                    if (existingUser.containsKey(field)) {
                        update.put(field, existingUser.get(field));
                    }
                }
                if (existingUser.get("attributes") != null) {
                    update.put("attributes", userAttributes(existingUser.get("attributes")));
                }
                update.put("emailVerified", true);
                update.put("requiredActions", retainedActions);
                restClient.put()
                        .uri("/admin/realms/{realm}/users/{subject}", realm, expectedSubject)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(update)
                        .retrieve()
                        .toBodilessEntity();
            }
            return new ProvisionedAdmin(expectedSubject, resolveDisplayName(existingUser, name), true);
        }

        String resolvedName = (name == null || name.isBlank()) ? "Initial Administrator" : name.trim();
        Optional<Map<?, ?>> existingUser = findInitialAdminUser(email, token);
        if (existingUser.isPresent()) {
            Map<?, ?> user = existingUser.get();
            if (!Boolean.TRUE.equals(user.get("enabled"))
                    || !hasAttribute(user, "neuroforgeInitialAdminSetup", "true")
                    || !(user.get("id") instanceof String subject)) {
                throw new IllegalStateException(
                        "A Keycloak account already uses the configured initial administrator email");
            }
            return new ProvisionedAdmin(subject, resolveDisplayName(user, resolvedName), false);
        }
        String subject = createUser(
                resolvedName,
                email,
                email,
                false,
                List.of("UPDATE_PASSWORD"),
                Map.of("neuroforgeInitialAdminSetup", List.of("true")));
        return new ProvisionedAdmin(subject, resolvedName, false);
    }

    private static String resolveDisplayName(Map<?, ?> user, String fallbackName) {
        String firstName = user.get("firstName") instanceof String fn ? fn.trim() : "";
        String lastName = user.get("lastName") instanceof String ln ? ln.trim() : "";
        String combined = (firstName + " " + lastName).trim();
        if (!combined.isBlank()) {
            return combined;
        }
        return (fallbackName == null || fallbackName.isBlank()) ? "Initial Administrator" : fallbackName.trim();
    }

    private static Map<String, List<String>> userAttributes(Object value) {
        Map<String, List<String>> attributes = new LinkedHashMap<>();
        if (value == null) {
            return attributes;
        }
        if (!(value instanceof Map<?, ?> existingAttributes)) {
            throw new IllegalStateException("Keycloak returned an invalid initial administrator attribute map");
        }
        for (Map.Entry<?, ?> entry : existingAttributes.entrySet()) {
            if (!(entry.getKey() instanceof String name) || !(entry.getValue() instanceof List<?> values)) {
                throw new IllegalStateException("Keycloak returned an invalid initial administrator attribute");
            }
            List<String> strings = new ArrayList<>();
            for (Object item : values) {
                if (!(item instanceof String stringValue)) {
                    throw new IllegalStateException("Keycloak returned an invalid initial administrator attribute");
                }
                strings.add(stringValue);
            }
            attributes.put(name, strings);
        }
        return attributes;
    }

    private static List<String> userRequiredActions(Object value) {
        List<String> actions = new ArrayList<>();
        if (value == null) {
            return actions;
        }
        if (!(value instanceof List<?> existingActions)) {
            throw new IllegalStateException("Keycloak returned an invalid initial administrator action list");
        }
        for (Object action : existingActions) {
            if (!(action instanceof String actionName)) {
                throw new IllegalStateException("Keycloak returned an invalid initial administrator action");
            }
            if (!actions.contains(actionName)) {
                actions.add(actionName);
            }
        }
        return actions;
    }

    private String createUser(
            String name,
            String email,
            String username,
            boolean emailVerified,
            List<String> requiredActions,
            Map<String, List<String>> attributes) {
        String token = adminToken();
        String firstName = name.trim();
        int separator = firstName.indexOf(' ');
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("username", username);
        user.put("email", email);
        user.put("emailVerified", emailVerified);
        user.put("enabled", true);
        user.put("firstName", separator < 0 ? firstName : firstName.substring(0, separator));
        user.put("lastName", separator < 0 ? "" : firstName.substring(separator + 1));
        if (!requiredActions.isEmpty()) {
            user.put("requiredActions", requiredActions);
        }
        if (!attributes.isEmpty()) {
            user.put("attributes", attributes);
        }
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

    public Optional<String> findPendingTransferUser(String email, long transferRequestId) {
        String token = adminToken();
        List<?> users = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/admin/realms/{realm}/users")
                        .queryParam("email", email)
                        .queryParam("exact", true)
                        .build(realm))
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (users == null) {
            throw new IllegalStateException("Keycloak did not return the user search result");
        }
        String expectedTransferId = Long.toString(transferRequestId);
        String matchingSubject = null;
        for (Object candidate : users) {
            if (!(candidate instanceof Map<?, ?> user)
                    || !(user.get("email") instanceof String existingEmail)
                    || !email.equalsIgnoreCase(existingEmail.trim())
                    || !Boolean.TRUE.equals(user.get("enabled"))
                    || !hasAttribute(user, "neuroforgeAdminTransferRequestId", expectedTransferId)) {
                continue;
            }
            if (!(user.get("id") instanceof String subject)) {
                throw new IllegalStateException("Keycloak returned a transfer identity without a subject");
            }
            if (matchingSubject != null) {
                throw new IllegalStateException("Multiple pending Keycloak identities match this administrator transfer");
            }
            matchingSubject = subject;
        }
        return Optional.ofNullable(matchingSubject);
    }

    private static boolean hasAttribute(Map<?, ?> user, String name, String expectedValue) {
        if (!(user.get("attributes") instanceof Map<?, ?> attributes)
                || !(attributes.get(name) instanceof List<?> values)) {
            return false;
        }
        return values.stream().anyMatch(expectedValue::equals);
    }

    private Optional<Map<?, ?>> findInitialAdminUser(String email, String token) {
        List<?> users = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/admin/realms/{realm}/users")
                        .queryParam("email", email)
                        .queryParam("exact", true)
                        .build(realm))
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (users == null) {
            throw new IllegalStateException("Keycloak did not return the user search result");
        }
        Map<?, ?> matchingUser = null;
        for (Object candidate : users) {
            if (!(candidate instanceof Map<?, ?> user)
                    || !(user.get("email") instanceof String existingEmail)
                    || !email.equalsIgnoreCase(existingEmail.trim())) {
                continue;
            }
            if (matchingUser != null) {
                throw new IllegalStateException(
                        "Multiple Keycloak accounts use the configured initial administrator email");
            }
            matchingUser = user;
        }
        return Optional.ofNullable(matchingUser);
    }

    public void ensureUsername(String subject, String username) {
        String token = adminToken();
        Map<?, ?> existing = restClient.get()
                .uri("/admin/realms/{realm}/users/{subject}", realm, subject)
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(Map.class);
        if (existing == null) {
            throw new IllegalStateException("Keycloak did not return the user's profile");
        }
        if (username.equals(existing.get("username"))) {
            return;
        }
        restClient.put()
                .uri("/admin/realms/{realm}/users/{subject}", realm, subject)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("username", username))
                .retrieve()
                .toBodilessEntity();
    }

    public boolean isUserEnabled(String subject) {
        String token = adminToken();
        Map<?, ?> user = restClient.get()
                .uri("/admin/realms/{realm}/users/{subject}", realm, subject)
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(Map.class);
        return user != null && Boolean.TRUE.equals(user.get("enabled"));
    }

    public void sendExecuteActionsEmail(
            String subject, List<String> actions, int lifespanSeconds, String targetClientId, String redirectUri) {
        String token = adminToken();
        restClient.put()
                .uri(uriBuilder -> {
                    var builder = uriBuilder
                            .path("/admin/realms/{realm}/users/{subject}/execute-actions-email")
                            .queryParam("lifespan", lifespanSeconds);
                    if (targetClientId != null && !targetClientId.isBlank()) {
                        builder.queryParam("client_id", targetClientId);
                    }
                    if (redirectUri != null && !redirectUri.isBlank()) {
                        builder.queryParam("redirect_uri", redirectUri);
                    }
                    return builder.build(realm, subject);
                })
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(actions)
                .retrieve()
                .toBodilessEntity();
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
        logoutUser(subject);
    }

    public void logoutUser(String subject) {
        String token = adminToken();
        restClient.post()
                .uri("/admin/realms/{realm}/users/{subject}/logout", realm, subject)
                .header("Authorization", "Bearer " + token)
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

    private synchronized String adminToken() {
        if (cachedAccessToken != null && Instant.now().isBefore(cachedTokenExpiresAt)) {
            return cachedAccessToken;
        }
        if (clientSecret.isBlank()) {
            throw new IllegalStateException("KEYCLOAK_ADMIN_CLIENT_SECRET must be configured for identity provisioning");
        }
        LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        Map<?, ?> token = restClient.post()
                .uri("/realms/{realm}/protocol/openid-connect/token", realm)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(Map.class);
        if (token == null || !(token.get("access_token") instanceof String accessToken)) {
            throw new IllegalStateException("Keycloak did not issue a service-account token");
        }
        long expiresIn = token.get("expires_in") instanceof Number number ? number.longValue() : 60L;
        cachedAccessToken = accessToken;
        cachedTokenExpiresAt = Instant.now().plusSeconds(Math.max(5L, expiresIn - 30L));
        return accessToken;
    }
}
