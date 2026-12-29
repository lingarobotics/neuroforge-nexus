package com.neuroforge.nexus.cicd.integration.sonarqube;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/**
 * HTTP client for SonarQube Server REST APIs.
 * SonarQube Cloud is excluded from current M3 scope.
 */
@Component
public class SonarQubeApiClient {
    static final List<String> FILE_METRICS = List.of("coverage", "lines_to_cover", "uncovered_lines",
            "duplicated_lines", "duplicated_blocks", "duplicated_lines_density");
    static final List<String> HISTORY_METRICS = java.util.stream.Stream.concat(FILE_METRICS.stream(),
            java.util.stream.Stream.of("bugs", "vulnerabilities", "code_smells", "duplicated_files", "security_hotspots")).toList();
    private final OutboundConnectionGuard outboundGuard;
    private final ProviderConnectionService connectionService;

    public SonarQubeApiClient(
            OutboundConnectionGuard outboundGuard,
            ProviderConnectionService connectionService) {
        this.outboundGuard = outboundGuard;
        this.connectionService = connectionService;
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> discoverProjects(ProviderConnection conn) {
        Map<String, Object> response = get(conn, "/api/projects/search?ps=100");
        if (!(response.get("components") instanceof List<?> components)) {
            throw invalidResponse();
        }
        return (List<Map<String, Object>>) components;
    }

    public Map<String, Object> getCeTask(ProviderConnection conn, String ceTaskId) {
        return get(conn, "/api/ce/task?id={ceTaskId}", ceTaskId);
    }

    public Map<String, Object> getQualityGateByAnalysisId(ProviderConnection conn, String analysisId) {
        return get(conn, "/api/qualitygates/project_status?analysisId={analysisId}", analysisId);
    }

    public Map<String, Object> getQualityGateByProjectKey(ProviderConnection conn, String projectKey) {
        return get(conn, "/api/qualitygates/project_status?projectKey={projectKey}", projectKey);
    }

    public Map<String, Object> getComponentMeasures(ProviderConnection conn, String projectKey) {
        return get(conn, "/api/measures/component?component={key}&metricKeys=bugs,vulnerabilities,code_smells,"
                + "coverage,duplicated_lines_density,sqale_rating", projectKey);
    }

    Map<String, Object> issues(ProviderConnection conn, String key, int page) {
        return get(conn, "/api/issues/search?components={key}&resolved=false&p={page}&ps=25", key, page);
    }

    Map<String, Object> hotspots(ProviderConnection conn, String key, int page) {
        return get(conn, "/api/hotspots/search?project={key}&p={page}&ps=25", key, page);
    }

    Map<String, Object> files(ProviderConnection conn, String key, int page) {
        return get(conn, "/api/measures/component_tree?component={key}&qualifiers=FIL&metricKeys="
                + String.join(",", FILE_METRICS)
                + "&s=metric&metricSort=duplicated_lines&asc=false&p={page}&ps=25", key, page);
    }

    Map<String, Object> lines(ProviderConnection conn, String file, int from, int to) {
        return get(conn, "/api/sources/lines?key={file}&from={from}&to={to}", file, from, to);
    }

    Map<String, Object> history(ProviderConnection conn, String key, int page) {
        return get(conn, "/api/measures/search_history?component={key}&metrics="
                + String.join(",", HISTORY_METRICS) + "&p={page}&ps=25", key, page);
    }

    public boolean matchesProject(ProviderConnection conn, String key) {
        return isProject(get(conn, "/api/components/show?component={key}", key), key);
    }

    private static boolean isProject(Map<String, Object> result, String key) {
        return result.get("component") instanceof Map<?, ?> component
                && key.equals(component.get("key")) && "TRK".equals(component.get("qualifier"));
    }

    /** Probe an unsaved candidate using only the guarded client for the selected provider. */
    public static boolean authenticated(RestClient client, String token) {
        return Boolean.TRUE.equals(get(client, token, "/api/authentication/validate").get("valid"));
    }

    public static void validateAccess(RestClient client, String token, String expectedLogin, List<String> keys) {
        if (!authenticated(client, token)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SonarQube rejected the API credential");
        }
        Object account = get(client, token, "/api/users/current").get("login");
        if (!(account instanceof String login) || login.isBlank()
                || (expectedLogin != null && !expectedLogin.equals(login))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unexpected SonarQube API account");
        }
        for (String key : keys) {
            if (!isProject(get(client, token, "/api/components/show?component={key}", key), key)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "SonarQube project identity mismatch");
            }
        }
    }

    private Map<String, Object> get(ProviderConnection connection, String path, Object... parameters) {
        var active = connectionService.getRequiredActive(connection.id, ProviderType.SONARQUBE);
        var client = outboundGuard.buildSecureRestClient(active.baseUrl, active.privateHost && active.hostApproved);
        return get(client, connectionService.decryptCredential(active), path, parameters);
    }

    private static Map<String, Object> get(RestClient client, String token, String path, Object... parameters) {
        if (token == null || token.isBlank() || token.indexOf(':') >= 0
                || token.chars().anyMatch(c -> c < 33 || c > 126)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid SonarQube API User Token is required");
        }
        try {
            Map<String, Object> result = client.get().uri(path, parameters)
                    .headers(headers -> headers.setBasicAuth(token, ""))
                    .retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                        String reason = switch (response.getStatusCode().value()) {
                            case 401 -> "SonarQube authentication failed. Check the API User Token";
                            case 403 -> "SonarQube denied access. Check API account permissions for this operation";
                            case 404 -> "SonarQube resource not found or inaccessible";
                            default -> "SonarQube API request failed";
                        };
                        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, reason);
                    })
                    .body(new ParameterizedTypeReference<>() {});
            if (result == null) throw invalidResponse();
            return result;
        } catch (RestClientException ex) {
            // Never send upstream bodies or credential-bearing request details to the generic IdP handler.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "SonarQube API response unavailable");
        }
    }

    private static ResponseStatusException invalidResponse() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid SonarQube API response");
    }
}
