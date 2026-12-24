package com.neuroforge.nexus.cicd.integration.sonarqube;

import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * HTTP client for SonarQube Server REST APIs.
 * SonarQube Cloud is excluded from current M3 scope.
 */
@Component
public class SonarQubeApiClient {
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
        Map<String, Object> response = client(conn).get()
                .uri("/api/projects/search?ps=100")
                .headers(h -> applyTokenAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (response == null || !(response.get("components") instanceof List<?> components)) {
            return List.of();
        }
        return (List<Map<String, Object>>) components;
    }

    public Map<String, Object> getCeTask(ProviderConnection conn, String ceTaskId) {
        return client(conn).get()
                .uri("/api/ce/task?id={ceTaskId}", ceTaskId)
                .headers(h -> applyTokenAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> getQualityGateByAnalysisId(ProviderConnection conn, String analysisId) {
        return client(conn).get()
                .uri("/api/qualitygates/project_status?analysisId={analysisId}", analysisId)
                .headers(h -> applyTokenAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> getQualityGateByProjectKey(ProviderConnection conn, String projectKey) {
        return client(conn).get()
                .uri("/api/qualitygates/project_status?projectKey={projectKey}", projectKey)
                .headers(h -> applyTokenAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> getComponentMeasures(ProviderConnection conn, String projectKey) {
        return client(conn).get()
                .uri("/api/measures/component?component={key}&metricKeys=bugs,vulnerabilities,code_smells,coverage,duplicated_lines_density,sqale_rating",
                        projectKey)
                .headers(h -> applyTokenAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    private RestClient client(ProviderConnection conn) {
        return outboundGuard.buildSecureRestClient(conn.baseUrl, conn.hostApproved);
    }

    private void applyTokenAuth(HttpHeaders headers, ProviderConnection conn) {
        String token = connectionService.decryptCredential(conn);
        if (token != null && !token.isBlank()) {
            headers.setBasicAuth(token, "");
        }
    }
}
