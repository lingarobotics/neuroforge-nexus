package com.neuroforge.nexus.cicd.integration.jenkins;

import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * HTTP client for Jenkins REST APIs.
 * Supports folder/job discovery, parameter discovery, deterministic queue-to-build correlation,
 * status polling, and build/queue cancellation.
 */
@Component
public class JenkinsApiClient {
    public static final String ANALYSIS_JOB = "NeuroForge-Code-Analysis";
    private static final Pattern QUEUE_ID_PATTERN = Pattern.compile("/queue/item/(\\d+)/?");

    private final OutboundConnectionGuard outboundGuard;
    private final ProviderConnectionService connectionService;

    public JenkinsApiClient(
            OutboundConnectionGuard outboundGuard,
            ProviderConnectionService connectionService) {
        this.outboundGuard = outboundGuard;
        this.connectionService = connectionService;
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> discoverJobs(ProviderConnection conn) {
        RestClient client = authorizedClient(conn);
        Map<String, Object> root = client.get()
                .uri("/api/json?tree=jobs[name,fullName,url,_class,jobs[name,fullName,url,_class]]")
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        List<Map<String, Object>> flattened = new ArrayList<>();
        if (root != null && root.get("jobs") instanceof List<?> jobs) {
            flattenJobs((List<Map<String, Object>>) jobs, "", flattened);
        }
        return flattened;
    }

    @SuppressWarnings("unchecked")
    private static void flattenJobs(
            List<Map<String, Object>> jobs, String prefix, List<Map<String, Object>> out) {
        for (Map<String, Object> job : jobs) {
            String name = String.valueOf(job.get("name"));
            String fullPath = prefix.isEmpty() ? name : prefix + "/" + name;
            String clazz = String.valueOf(job.getOrDefault("_class", ""));
            if (clazz.contains("Folder") && job.get("jobs") instanceof List<?> nested) {
                flattenJobs((List<Map<String, Object>>) nested, fullPath, out);
            } else {
                out.add(Map.of(
                        "name", name,
                        "fullPath", fullPath,
                        "url", String.valueOf(job.getOrDefault("url", "")),
                        "type", clazz
                ));
            }
        }
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> discoverJobParameters(ProviderConnection conn, String jobPath) {
        String encodedPath = toJenkinsJobUriPath(jobPath);
        Map<String, Object> job = authorizedClient(conn).get()
                .uri(encodedPath + "/api/json?tree=property[parameterDefinitions[name,type,description,defaultParameterValue[value],choices]]")
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        List<Map<String, Object>> params = new ArrayList<>();
        if (job != null && job.get("property") instanceof List<?> props) {
            for (Object propObj : props) {
                if (propObj instanceof Map<?, ?> prop && prop.get("parameterDefinitions") instanceof List<?> defs) {
                    for (Object defObj : defs) {
                        if (defObj instanceof Map<?, ?> def) {
                            params.add((Map<String, Object>) def);
                        }
                    }
                }
            }
        }
        return params;
    }

    public Long triggerJob(ProviderConnection conn, String jobPath, Map<String, Object> parameters) {
        String encodedPath = toJenkinsJobUriPath(jobPath);
        RestClient client = authorizedClient(conn);
        ResponseEntity<Void> response;
        if (parameters != null && !parameters.isEmpty()) {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            parameters.forEach((k, v) -> {
                if (v != null) {
                    form.add(k, String.valueOf(v));
                }
            });
            response = client.post()
                    .uri(encodedPath + "/buildWithParameters")
                    .headers(h -> applyAuth(h, conn))
                    .body(form)
                    .retrieve()
                    .toBodilessEntity();
        } else {
            response = client.post()
                    .uri(encodedPath + "/build")
                    .headers(h -> applyAuth(h, conn))
                    .retrieve()
                    .toBodilessEntity();
        }

        URI location = response.getHeaders().getLocation();
        if (location == null) {
            return null;
        }
        Matcher matcher = QUEUE_ID_PATTERN.matcher(location.toString());
        return matcher.find() ? Long.parseLong(matcher.group(1)) : null;
    }

    public Map<String, Object> getQueueItem(ProviderConnection conn, long queueId) {
        return authorizedClient(conn).get()
                .uri("/queue/item/{queueId}/api/json", queueId)
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public Map<String, Object> getBuildStatus(ProviderConnection conn, String jobPath, int buildNumber) {
        String encodedPath = toJenkinsJobUriPath(jobPath);
        return authorizedClient(conn).get()
                .uri(encodedPath + "/{buildNumber}/api/json?tree=number,result,building,timestamp,duration,url,queueId", buildNumber)
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public void stopBuild(ProviderConnection conn, String jobPath, int buildNumber) {
        String encodedPath = toJenkinsJobUriPath(jobPath);
        authorizedClient(conn).post()
                .uri(encodedPath + "/{buildNumber}/stop", buildNumber)
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .toBodilessEntity();
    }

    public void cancelQueueItem(ProviderConnection conn, long queueId) {
        authorizedClient(conn).post()
                .uri("/queue/cancelItem?id={queueId}", queueId)
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .toBodilessEntity();
    }

    public String getConsoleLog(ProviderConnection conn, String jobPath, int buildNumber) {
        String encodedPath = toJenkinsJobUriPath(jobPath);
        String body = authorizedClient(conn).get()
                .uri(encodedPath + "/{buildNumber}/consoleText", buildNumber)
                .headers(h -> applyAuth(h, conn))
                .retrieve()
                .body(String.class);
        if (body == null) {
            return "";
        }
        int maxChars = 200_000;
        if (body.length() > maxChars) {
            return body.substring(body.length() - maxChars);
        }
        return body;
    }

    public static final class ArtifactHttpException extends RuntimeException {
        public final int status;

        public ArtifactHttpException(int status) {
            super("Jenkins artifact HTTP " + status);
            this.status = status;
        }

        public boolean permanent() {
            return (status >= 300 && status < 400) || switch (status) {
                case 400, 401, 403, 404, 405, 410 -> true;
                default -> false;
            };
        }
    }

    public byte[] executionArtifact(ProviderConnection conn, String job, int number, String kind) {
        // Jenkinsfile.analysis archives the scanner evidence under backend/.
        String file = ANALYSIS_JOB.equals(job) && "sonar".equals(kind) ? "backend/{file}" : "{file}";
        return authorizedClient(conn).get().uri(toJenkinsJobUriPath(job) + "/{number}/artifact/" + file, number, kind + ".json")
                .headers(h -> applyAuth(h, conn)).exchange((request, response) -> {
                    int status = response.getStatusCode().value();
                    if (status != 200) throw new ArtifactHttpException(status);
                    byte[] bytes = response.getBody().readNBytes(8193);
                    if (bytes.length > 8192) throw new IllegalArgumentException("Evidence too large");
                    return bytes;
                });
    }

    private RestClient authorizedClient(ProviderConnection conn) {
        return outboundGuard.buildSecureRestClient(conn.baseUrl, conn.privateHost && conn.hostApproved);
    }

    private void applyAuth(org.springframework.http.HttpHeaders headers, ProviderConnection conn) {
        String secret = connectionService.decryptCredential(conn);
        if (conn.usernameOrAppId != null && !conn.usernameOrAppId.isBlank() && secret != null) {
            headers.setBasicAuth(conn.usernameOrAppId, secret);
        }
    }

    static String toJenkinsJobUriPath(String jobPath) {
        int start = 0;
        int end = jobPath.length();
        while (start < end && jobPath.charAt(start) == '/') {
            start++;
        }
        while (end > start && jobPath.charAt(end - 1) == '/') {
            end--;
        }
        String[] segments = jobPath.substring(start, end).split("/");
        StringBuilder sb = new StringBuilder();
        for (String segment : segments) {
            if (!segment.isBlank()) {
                sb.append("/job/").append(URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"));
            }
        }
        return sb.toString();
    }
}
