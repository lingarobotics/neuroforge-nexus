package com.neuroforge.nexus.cicd.integration.sonarqube;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Narrow HTTP client for the isolated SonarScanner runner service.
 * The Spring Boot API never executes shell commands or sonar-scanner directly.
 */
@Component
public class ScannerRunnerClient {
    private final String runnerBaseUrl;
    private final String runnerApiToken;

    public ScannerRunnerClient(
            @Value("${cicd.scanner-runner-url:http://localhost:8095}") String runnerBaseUrl,
            @Value("${cicd.scanner-runner-token:}") String runnerApiToken) {
        this.runnerBaseUrl = runnerBaseUrl;
        this.runnerApiToken = runnerApiToken;
    }

    public Map<String, Object> submitScanJob(Map<String, Object> jobPayload) {
        RestClient client = RestClient.builder().baseUrl(runnerBaseUrl).build();
        return client.post()
                .uri("/api/v1/scanner/jobs")
                .headers(h -> {
                    if (runnerApiToken != null && !runnerApiToken.isBlank()) {
                        h.setBearerAuth(runnerApiToken);
                    }
                })
                .body(jobPayload)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> getJobStatus(String runnerJobId) {
        RestClient client = RestClient.builder().baseUrl(runnerBaseUrl).build();
        return client.get()
                .uri("/api/v1/scanner/jobs/{jobId}", runnerJobId)
                .headers(h -> {
                    if (runnerApiToken != null && !runnerApiToken.isBlank()) {
                        h.setBearerAuth(runnerApiToken);
                    }
                })
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }
}
