package com.neuroforge.nexus.cicd.integration.github;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * HTTP client for GitHub.com REST APIs (GitHub App & GitHub Actions).
 * GHES is intentionally excluded from M3 scope.
 */
@Component
public class GitHubApiClient {
    private static final String GITHUB_ACCEPT = "application/vnd.github+json";
    private static final String GITHUB_API_VERSION = "2022-11-28";

    private final OutboundConnectionGuard outboundGuard;
    private final CicdProperties properties;

    public GitHubApiClient(OutboundConnectionGuard outboundGuard, CicdProperties properties) {
        this.outboundGuard = outboundGuard;
        this.properties = properties;
    }

    public String createAppJwt(String appId, String pemPrivateKey) {
        try {
            PrivateKey privateKey = parseRsaPrivateKey(pemPrivateKey);
            Instant now = Instant.now();
            String headerJson = "{\"alg\":\"RS256\",\"typ\":\"JWT\"}";
            String payloadJson = "{\"iat\":" + (now.getEpochSecond() - 60)
                    + ",\"exp\":" + (now.getEpochSecond() + 540)
                    + ",\"iss\":\"" + appId.replace("\"", "") + "\"}";

            Base64.Encoder urlEncoder = Base64.getUrlEncoder().withoutPadding();
            String header = urlEncoder.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));
            String payload = urlEncoder.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
            String signingInput = header + "." + payload;

            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(privateKey);
            signature.update(signingInput.getBytes(StandardCharsets.UTF_8));
            String sig = urlEncoder.encodeToString(signature.sign());
            return signingInput + "." + sig;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign GitHub App JWT", ex);
        }
    }

    public String createInstallationAccessToken(String apiBaseUrl, String appId, String pemPrivateKey, long installationId) {
        String appJwt = createAppJwt(appId, pemPrivateKey);
        RestClient client = client(apiBaseUrl);
        Map<String, Object> response = client.post()
                .uri("/app/installations/{installationId}/access_tokens", installationId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + appJwt)
                .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (response == null || response.get("token") == null) {
            throw new IllegalStateException("GitHub did not return an installation access token");
        }
        return response.get("token").toString();
    }

    public Map<String, Object> getInstallation(String apiBaseUrl, String appId, String pemPrivateKey, long installationId) {
        String appJwt = createAppJwt(appId, pemPrivateKey);
        return client(apiBaseUrl).get()
                .uri("/app/installations/{installationId}", installationId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + appJwt)
                .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> listInstallationRepositories(String apiBaseUrl, String installationToken) {
        Map<String, Object> response = client(apiBaseUrl).get()
                .uri("/installation/repositories?per_page=100")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + installationToken)
                .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (response == null || !(response.get("repositories") instanceof List<?> repos)) {
            return List.of();
        }
        return (List<Map<String, Object>>) repos;
    }

    public Map<String, Object> getRepositoryById(String apiBaseUrl, String installationToken, String externalRepoId) {
        return client(apiBaseUrl).get()
                .uri("/repositories/{id}", externalRepoId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + installationToken)
                .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public List<Map<String, Object>> listBranches(String apiBaseUrl, String installationToken, String owner, String repo) {
        List<Map<String, Object>> response = client(apiBaseUrl).get()
                .uri("/repos/{owner}/{repo}/branches?per_page=100", owner, repo)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + installationToken)
                .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        return response == null ? List.of() : response;
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> listWorkflows(String apiBaseUrl, String installationToken, String owner, String repo) {
        Map<String, Object> response = client(apiBaseUrl).get()
                .uri("/repos/{owner}/{repo}/actions/workflows?per_page=100", owner, repo)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + installationToken)
                .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (response == null || !(response.get("workflows") instanceof List<?> workflows)) {
            return List.of();
        }
        return (List<Map<String, Object>>) workflows;
    }

    public Map<String, Object> dispatchWorkflow(
            String apiBaseUrl,
            String installationToken,
            String owner,
            String repo,
            String workflowId,
            String ref,
            Map<String, Object> inputs) {
        return client(apiBaseUrl).post()
                .uri("/repos/{owner}/{repo}/actions/workflows/{workflowId}/dispatches",
                        owner, repo, workflowIdentifier(workflowId))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + installationToken)
                .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("ref", ref, "inputs", inputs == null ? Map.of() : inputs, "return_run_details", true))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public static String workflowIdentifier(String configured) {
        return configured.trim().replaceFirst("^\\.github/workflows/", "");
    }

    private record RunPage(int total_count, List<Map<String, Object>> workflow_runs) {}

    public List<Map<String, Object>> listWorkflowRuns(
            String apiBaseUrl, String installationToken, String owner, String repo,
            String workflow, String branch, Instant since) {
        List<Map<String, Object>> runs = new ArrayList<>();
        RestClient github = client(apiBaseUrl);
        // Filtered GitHub searches are capped at 1,000. Never infer uniqueness from a partial result.
        for (int page = 1; page <= 10; page++) {
            RunPage result = github.get()
                    .uri("/repos/{owner}/{repo}/actions/workflows/{workflow}/runs"
                                    + "?event=workflow_dispatch&branch={branch}&created={created}&per_page=100&page={page}",
                            owner, repo, workflowIdentifier(workflow), branch, ">=" + since, page)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + installationToken)
                    .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                    .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                    .retrieve()
                    .body(RunPage.class);
            if (result == null || result.workflow_runs() == null || result.total_count() > 1000) {
                break;
            }
            runs.addAll(result.workflow_runs());
            if (runs.size() == result.total_count()) {
                return runs;
            }
            if (result.workflow_runs().size() < 100) {
                break;
            }
        }
        throw new RestClientException("Incomplete GitHub run listing");
    }

    public Map<String, Object> getWorkflowRun(String apiBaseUrl, String installationToken, String owner, String repo, long runId) {
        return client(apiBaseUrl).get()
                .uri("/repos/{owner}/{repo}/actions/runs/{runId}", owner, repo, runId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + installationToken)
                .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public void cancelWorkflowRun(String apiBaseUrl, String installationToken, String owner, String repo, long runId) {
        client(apiBaseUrl).post()
                .uri("/repos/{owner}/{repo}/actions/runs/{runId}/cancel", owner, repo, runId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + installationToken)
                .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .retrieve()
                .toBodilessEntity();
    }

    public void rerunWorkflowRun(String apiBaseUrl, String installationToken, String owner, String repo, long runId) {
        client(apiBaseUrl).post()
                .uri("/repos/{owner}/{repo}/actions/runs/{runId}/rerun", owner, repo, runId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + installationToken)
                .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                .retrieve()
                .toBodilessEntity();
    }

    public String branchRevision(String base, String token, String owner, String repo, String branch) {
        var response = client(base).get().uri("/repos/{owner}/{repo}/commits/{branch}", owner, repo, branch)
                .headers(h -> h.setBearerAuth(token)).retrieve().body(Map.class);
        if (response == null || !(response.get("sha") instanceof String sha) || !sha.matches("[0-9a-f]{40}")) {
            throw new IllegalStateException("Cannot resolve revision");
        }
        return sha;
    }

    public byte[] executionArtifact(String base, String token, String fullName, long run, int attempt, String kind) {
        String name = "nexus-" + kind + "-" + attempt;
        String path = "/repos/" + fullName + "/actions";
        var list = client(base).get().uri(path + "/runs/{run}/artifacts?name={name}&per_page=2", run, name)
                .headers(h -> h.setBearerAuth(token)).retrieve().body(tools.jackson.databind.JsonNode.class);
        if (list == null || list.path("total_count").asInt() != 1) throw new IllegalStateException("Missing unique artifact");
        var artifact = list.path("artifacts").path(0);
        if (!name.equals(artifact.path("name").asString()) || artifact.path("id").asLong() <= 0
                || artifact.path("workflow_run").path("id").asLong() != run || artifact.path("size_in_bytes").asLong() > 65536) {
            throw new IllegalArgumentException("Unexpected artifact identity");
        }
        var link = client(base).get().uri(path + "/artifacts/{id}/zip", artifact.path("id").asLong())
                .headers(h -> h.setBearerAuth(token)).retrieve().toBodilessEntity();
        var url = link.getHeaders().getLocation();
        if (link.getStatusCode().value() != 302 || url == null || !"https".equals(url.getScheme())
                || url.getHost() == null || url.getUserInfo() != null || url.getPort() != -1
                || !(url.getHost().endsWith(".blob.core.windows.net") || url.getHost().endsWith(".actions.githubusercontent.com"))) {
            throw new IllegalArgumentException("Unexpected artifact download origin");
        }
        // Fetch the provider's signed object with a fresh client and no installation credentials.
        return client("https://" + url.getHost()).get().uri(url).exchange((request, response) -> {
            if (response.getStatusCode().value() != 200) throw new IllegalStateException("Download unavailable");
            byte[] archive = response.getBody().readNBytes(65537);
            if (archive.length > 65536) throw new IllegalArgumentException("Artifact too large");
            try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(archive))) {
                var entry = zip.getNextEntry();
                if (entry == null || !(kind + ".json").equals(entry.getName())) throw new IllegalArgumentException("Unexpected file");
                byte[] bytes = zip.readNBytes(8193);
                if (bytes.length > 8192 || zip.getNextEntry() != null) throw new IllegalArgumentException("Invalid evidence");
                return bytes;
            }
        });
    }

    private RestClient client(String apiBaseUrl) {
        String effective = (apiBaseUrl == null || apiBaseUrl.isBlank())
                ? properties.getGithubApiBaseUrl()
                : apiBaseUrl;
        return outboundGuard.buildSecureRestClient(effective, false);
    }

    private static PrivateKey parseRsaPrivateKey(String pem) throws Exception {
        String normalized = pem.replace("\r", "").trim();
        if (normalized.contains("BEGIN PRIVATE KEY")) {
            String base64 = normalized
                    .replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] pkcs8 = Base64.getDecoder().decode(base64);
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        }
        if (normalized.contains("BEGIN RSA PRIVATE KEY")) {
            String base64 = normalized
                    .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                    .replace("-----END RSA PRIVATE KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] pkcs1 = Base64.getDecoder().decode(base64);
            byte[] pkcs8 = wrapPkcs1InPkcs8(pkcs1);
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        }
        throw new IllegalArgumentException("Unsupported PEM private key format");
    }

    private static byte[] wrapPkcs1InPkcs8(byte[] pkcs1) {
        // PKCS#8 header for RSA: SEQUENCE { INTEGER 0, SEQUENCE { OID rsaEncryption, NULL }, OCTET STRING pkcs1 }
        byte[] rsaOid = new byte[] {
            0x30, 0x0d, 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86,
            (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00
        };
        byte[] version = new byte[] { 0x02, 0x01, 0x00 };
        byte[] octetHeader = encodeTagAndLength(0x04, pkcs1.length);
        int innerLen = version.length + rsaOid.length + octetHeader.length + pkcs1.length;
        byte[] seqHeader = encodeTagAndLength(0x30, innerLen);
        byte[] out = new byte[seqHeader.length + innerLen];
        int pos = 0;
        System.arraycopy(seqHeader, 0, out, pos, seqHeader.length); pos += seqHeader.length;
        System.arraycopy(version, 0, out, pos, version.length); pos += version.length;
        System.arraycopy(rsaOid, 0, out, pos, rsaOid.length); pos += rsaOid.length;
        System.arraycopy(octetHeader, 0, out, pos, octetHeader.length); pos += octetHeader.length;
        System.arraycopy(pkcs1, 0, out, pos, pkcs1.length);
        return out;
    }

    private static byte[] encodeTagAndLength(int tag, int length) {
        if (length < 128) {
            return new byte[] { (byte) tag, (byte) length };
        }
        if (length < 256) {
            return new byte[] { (byte) tag, (byte) 0x81, (byte) length };
        }
        return new byte[] { (byte) tag, (byte) 0x82, (byte) (length >> 8), (byte) (length & 0xFF) };
    }
}
