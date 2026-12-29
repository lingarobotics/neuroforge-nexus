package com.neuroforge.nexus.cicd.service;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.GitHubInstallationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.WebhookProcessingStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.WebhookProviderType;
import com.neuroforge.nexus.cicd.domain.CicdWebhookEvent;
import com.neuroforge.nexus.cicd.domain.GitHubAppInstallation;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.domain.SonarQubeAnalysis;
import com.neuroforge.nexus.cicd.integration.github.GitHubWorkflowRun;
import com.neuroforge.nexus.cicd.integration.sonarqube.SonarQubeService;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import com.neuroforge.nexus.cicd.repository.CicdWebhookEventRepository;
import com.neuroforge.nexus.cicd.repository.GitHubAppInstallationRepository;
import com.neuroforge.nexus.cicd.repository.ProviderConnectionRepository;
import com.neuroforge.nexus.cicd.repository.RepositoryIntegrationRepository;
import com.neuroforge.nexus.cicd.repository.SonarQubeAnalysisRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Processes inbound webhooks from GitHub Actions, Jenkins, and SonarQube
 * with signature verification, delivery ID deduplication, correlation validation,
 * and monotonic state transitions.
 */
@Service
public class WebhookProcessingService {
    private final CicdWebhookEventRepository webhookEvents;
    private final CicdBuildAttemptRepository attempts;
    private final GitHubAppInstallationRepository installations;
    private final RepositoryIntegrationRepository repositories;
    private final ProviderConnectionRepository connections;
    private final SonarQubeAnalysisRepository sonarAnalyses;
    private final ProviderConnectionService connectionService;
    private final BuildExecutionService buildService;
    private final SonarQubeService sonarService;
    private final CicdProperties properties;
    private final ObjectMapper objectMapper;

    public WebhookProcessingService(
            CicdWebhookEventRepository webhookEvents,
            CicdBuildAttemptRepository attempts,
            GitHubAppInstallationRepository installations,
            RepositoryIntegrationRepository repositories,
            ProviderConnectionRepository connections,
            SonarQubeAnalysisRepository sonarAnalyses,
            ProviderConnectionService connectionService,
            BuildExecutionService buildService,
            SonarQubeService sonarService,
            CicdProperties properties,
            ObjectMapper objectMapper) {
        this.webhookEvents = webhookEvents;
        this.attempts = attempts;
        this.installations = installations;
        this.repositories = repositories;
        this.connections = connections;
        this.sonarAnalyses = sonarAnalyses;
        this.connectionService = connectionService;
        this.buildService = buildService;
        this.sonarService = sonarService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public CicdWebhookEvent processGitHubWebhook(
            String deliveryId, String eventType, String signatureHeader, String rawBody) {
        if (deliveryId == null || deliveryId.isBlank() || eventType == null || eventType.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing GitHub delivery ID or event header");
        }
        Optional<CicdWebhookEvent> existing = webhookEvents.findByProviderTypeAndDeliveryId(
                WebhookProviderType.GITHUB_ACTIONS, deliveryId);
        if (existing.isPresent()) {
            return existing.get();
        }

        String secret = resolveGitHubWebhookSecret();
        boolean signatureValid = verifyHmacSha256(secret, rawBody, signatureHeader, "sha256=");
        Map<String, Object> payload = parsePayload(rawBody);

        CicdWebhookEvent event = new CicdWebhookEvent();
        event.providerType = WebhookProviderType.GITHUB_ACTIONS;
        event.deliveryId = deliveryId;
        event.eventType = eventType;
        event.signatureValid = signatureValid;
        event.payload = payload;

        if (!signatureValid) {
            event.processingStatus = WebhookProcessingStatus.REJECTED;
            event.processingNote = "Invalid X-Hub-Signature-256";
            event.processedAt = LocalDateTime.now();
            webhookEvents.save(event);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid GitHub webhook signature");
        }

        try {
            if ("workflow_run".equalsIgnoreCase(eventType)) {
                handleGitHubWorkflowRun(event, payload);
            } else if ("installation".equalsIgnoreCase(eventType)) {
                handleGitHubInstallationEvent(event, payload);
            } else {
                event.processingStatus = WebhookProcessingStatus.IGNORED;
                event.processingNote = "Unhandled GitHub event type: " + eventType;
            }
        } catch (Exception ex) {
            event.processingStatus = WebhookProcessingStatus.FAILED;
            event.processingNote = ex.getMessage();
        }
        event.processedAt = LocalDateTime.now();
        return webhookEvents.save(event);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public CicdWebhookEvent processJenkinsWebhook(
            String deliveryId, String secretHeader, String rawBody) {
        if (deliveryId == null || deliveryId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing Jenkins delivery ID");
        }
        Optional<CicdWebhookEvent> existing = webhookEvents.findByProviderTypeAndDeliveryId(
                WebhookProviderType.JENKINS, deliveryId);
        if (existing.isPresent()) {
            return existing.get();
        }

        Map<String, Object> payload = parsePayload(rawBody);
        String correlationUuid = payload.get("correlationUuid") == null
                ? null
                : String.valueOf(payload.get("correlationUuid"));

        CicdBuildAttempt attempt = correlationUuid == null
                ? null
                : attempts.findByCorrelationUuid(correlationUuid).orElse(null);

        boolean signatureValid = false;
        if (attempt != null && attempt.pipeline.providerConnection != null) {
            String expectedSecret = connectionService.decryptWebhookSecret(attempt.pipeline.providerConnection);
            signatureValid = expectedSecret != null && !expectedSecret.isBlank()
                    && secretHeader != null
                    && MessageDigest.isEqual(
                            expectedSecret.getBytes(StandardCharsets.UTF_8),
                            secretHeader.getBytes(StandardCharsets.UTF_8));
        }

        CicdWebhookEvent event = new CicdWebhookEvent();
        event.providerType = WebhookProviderType.JENKINS;
        event.deliveryId = deliveryId;
        event.eventType = "jenkins.build";
        event.signatureValid = signatureValid;
        event.correlationUuid = correlationUuid;
        event.buildAttempt = attempt;
        event.payload = payload;

        if (!signatureValid) {
            event.processingStatus = WebhookProcessingStatus.REJECTED;
            event.processingNote = "Invalid or unconfigured Jenkins webhook secret";
            event.processedAt = LocalDateTime.now();
            webhookEvents.save(event);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Jenkins webhook authentication");
        }

        if (attempt != null) {
            if (payload.get("buildNumber") instanceof Number num) {
                attempt.jenkinsBuildNumber = num.intValue();
            }
            if (payload.get("buildUrl") != null) {
                attempt.providerExecutionUrl = String.valueOf(payload.get("buildUrl"));
            }
            String statusStr = String.valueOf(payload.getOrDefault("status", ""));
            BuildStatus mapped = switch (statusStr.toUpperCase()) {
                case "STARTED", "IN_PROGRESS" -> BuildStatus.IN_PROGRESS;
                case "SUCCESS", "SUCCEEDED" -> BuildStatus.SUCCEEDED;
                case "ABORTED", "CANCELLED" -> BuildStatus.CANCELLED;
                case "FAILURE", "FAILED", "UNSTABLE" -> BuildStatus.FAILED;
                default -> null;
            };
            BuildExecutionService.applyMonotonicStatus(attempt, mapped);
            attempts.save(attempt);
            buildService.syncParentBuildStatus(attempt);
            event.processingStatus = WebhookProcessingStatus.PROCESSED;
            event.processingNote = "Correlated to BuildAttempt " + attempt.id;
        } else {
            event.processingStatus = WebhookProcessingStatus.IGNORED;
            event.processingNote = "No matching BuildAttempt found for correlationUuid";
        }
        event.processedAt = LocalDateTime.now();
        return webhookEvents.save(event);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public CicdWebhookEvent processSonarQubeWebhook(
            String deliveryId, String signatureHeader, String rawBody) {
        if (deliveryId == null || deliveryId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing SonarQube delivery ID");
        }
        Optional<CicdWebhookEvent> existing = webhookEvents.findByProviderTypeAndDeliveryId(
                WebhookProviderType.SONARQUBE, deliveryId);
        if (existing.isPresent()) {
            return existing.get();
        }

        Map<String, Object> payload = parsePayload(rawBody);
        String taskId = payload.get("taskId") == null ? null : String.valueOf(payload.get("taskId"));
        SonarQubeAnalysis analysis = taskId == null ? null : sonarAnalyses.findAllByCeTaskId(taskId).stream()
                .filter(a -> a.evidenceServerId != null && verifyHmacSha256(
                        connectionService.decryptWebhookSecret(a.association.connection), rawBody, signatureHeader, ""))
                .reduce((first, second) -> { throw new ResponseStatusException(HttpStatus.CONFLICT, "Ambiguous task"); })
                .orElse(null);

        boolean signatureValid = false;
        if (analysis != null) {
            String expectedSecret = connectionService.decryptWebhookSecret(analysis.association.connection);
            signatureValid = verifyHmacSha256(expectedSecret, rawBody, signatureHeader, "");
        }

        CicdWebhookEvent event = new CicdWebhookEvent();
        event.providerType = WebhookProviderType.SONARQUBE;
        event.deliveryId = deliveryId;
        event.eventType = "sonarqube.analysis";
        event.signatureValid = signatureValid;
        event.payload = payload;
        if (analysis != null) {
            event.buildAttempt = analysis.buildAttempt;
        }

        if (!signatureValid) {
            event.processingStatus = WebhookProcessingStatus.REJECTED;
            event.processingNote = "Invalid SonarQube HMAC signature";
            event.processedAt = LocalDateTime.now();
            webhookEvents.save(event);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid SonarQube webhook signature");
        }

        sonarService.pollSonarQubeInternal(analysis);
        event.processingStatus = WebhookProcessingStatus.PROCESSED;
        event.processingNote = "Updated SonarQubeAnalysis " + analysis.id;
        event.processedAt = LocalDateTime.now();
        return webhookEvents.save(event);
    }

    private void handleGitHubWorkflowRun(CicdWebhookEvent event, Map<String, Object> payload) {
        if (!(payload.get("workflow_run") instanceof Map<?, ?> run)
                || !(payload.get("repository") instanceof Map<?, ?> repoMap)) {
            event.processingStatus = WebhookProcessingStatus.IGNORED;
            event.processingNote = "Missing workflow_run or repository object";
            return;
        }
        String externalRepoId = String.valueOf(repoMap.get("id"));
        RepositoryIntegration registeredRepo = repositories
                .findByProviderTypeAndExternalRepoId(
                        com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryProviderType.GITHUB, externalRepoId)
                .orElse(null);
        if (registeredRepo == null) {
            event.processingStatus = WebhookProcessingStatus.IGNORED;
            event.processingNote = "Unregistered GitHub repository ID: " + externalRepoId;
            return;
        }

        // One delivery cannot prove a UUID match is unique. Let polling discover unbound runs.
        Long runId = GitHubWorkflowRun.positiveId(run.get("id"));
        var ids = runId == null ? List.<Long>of() : attempts.findIdsByGithubRunId(runId);
        var attempt = ids.size() == 1 ? attempts.findForGitHubReconciliation(ids.getFirst()).orElse(null) : null;
        if (attempt == null || !attempt.pipeline.repositoryIntegration.id.equals(registeredRepo.id)) {
            event.processingStatus = WebhookProcessingStatus.IGNORED;
            event.processingNote = "No unique bound BuildAttempt for repository " + externalRepoId + " and runId " + runId;
            return;
        }

        var verified = GitHubWorkflowRun.verified(attempt, run);
        if (verified == null || !buildService.applyGitHubRun(attempt, verified)) {
            event.processingStatus = WebhookProcessingStatus.IGNORED;
            event.processingNote = "Unverified, stale or terminal workflow run";
            return;
        }
        attempts.save(attempt);
        buildService.syncParentBuildStatus(attempt);

        event.buildAttempt = attempt;
        event.correlationUuid = attempt.correlationUuid;
        event.processingStatus = WebhookProcessingStatus.PROCESSED;
        event.processingNote = "Updated BuildAttempt " + attempt.id + " to " + attempt.status;
    }

    private void handleGitHubInstallationEvent(CicdWebhookEvent event, Map<String, Object> payload) {
        String action = payload.get("action") == null ? "" : String.valueOf(payload.get("action"));
        if (payload.get("installation") instanceof Map<?, ?> instMap && instMap.get("id") instanceof Number instIdNum) {
            long instId = instIdNum.longValue();
            installations.findByInstallationId(instId).ifPresent(inst -> {
                if ("deleted".equalsIgnoreCase(action)) {
                    inst.lifecycleStatus = GitHubInstallationStatus.REVOKED;
                    installations.save(inst);
                    for (RepositoryIntegration repo : repositories.findAllByGithubInstallationId(inst.id)) {
                        repo.status = RepositoryStatus.REVOKED;
                        repositories.save(repo);
                    }
                } else if ("suspend".equalsIgnoreCase(action)) {
                    inst.lifecycleStatus = GitHubInstallationStatus.SUSPENDED;
                    installations.save(inst);
                } else if ("unsuspend".equalsIgnoreCase(action)) {
                    inst.lifecycleStatus = GitHubInstallationStatus.ACTIVE;
                    installations.save(inst);
                }
            });
            event.processingStatus = WebhookProcessingStatus.PROCESSED;
            event.processingNote = "Processed installation action: " + action;
        } else {
            event.processingStatus = WebhookProcessingStatus.IGNORED;
            event.processingNote = "Missing installation.id";
        }
    }

    private String resolveGitHubWebhookSecret() {
        List<ProviderConnection> ghConnections = connections.findAllByProviderTypeOrderByIdAsc(ProviderType.GITHUB_APP);
        for (ProviderConnection conn : ghConnections) {
            String decrypted = connectionService.decryptWebhookSecret(conn);
            if (decrypted != null && !decrypted.isBlank()) {
                return decrypted;
            }
        }
        return properties.getGithubWebhookSecret();
    }

    public static boolean verifyHmacSha256(
            String secret, String rawBody, String signatureHeader, String expectedPrefix) {
        if (secret == null || secret.isBlank() || signatureHeader == null || rawBody == null) {
            return false;
        }
        String supplied = signatureHeader.trim();
        if (!expectedPrefix.isEmpty()) {
            if (!supplied.startsWith(expectedPrefix)) {
                return false;
            }
            supplied = supplied.substring(expectedPrefix.length());
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8));
            String expectedHex = HexFormat.of().formatHex(digest);
            return MessageDigest.isEqual(
                    expectedHex.toLowerCase().getBytes(StandardCharsets.UTF_8),
                    supplied.toLowerCase().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            return false;
        }
    }

    private Map<String, Object> parsePayload(String rawBody) {
        try {
            return objectMapper.readValue(rawBody, new TypeReference<>() {});
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Webhook payload must be valid JSON", ex);
        }
    }
}
