package com.neuroforge.nexus.cicd.config;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for Milestone 3 CI/CD & engineering operations.
 * Bound via Spring Boot relaxed binding from environment variables (CICD_*) or YAML.
 */
@Component
@ConfigurationProperties(prefix = "cicd")
public class CicdProperties {
    // Non-secret expectations only. The API credential belongs to the encrypted provider row.
    public record SonarAccount(String baseUrl, String login, String projectKey, String jenkinsScannerUrl) {}
    private Map<Long, SonarAccount> sonarAccounts = Map.of();

    public Map<Long, SonarAccount> getSonarAccounts() {
        return sonarAccounts;
    }

    public void setSonarAccounts(Map<Long, SonarAccount> sonarAccounts) {
        this.sonarAccounts = Map.copyOf(sonarAccounts);
    }

    private String credentialEncryptionKey = "";
    private String githubApiBaseUrl = "https://api.github.com";
    private String githubWebBaseUrl = "https://github.com";
    private String githubAppSlug = "";
    private String githubWebhookSecret = "";
    private long reconciliationPollIntervalMs = 30000L;
    private int httpConnectTimeoutMs = 5000;
    private int httpReadTimeoutMs = 15000;
    private long productionApprovalExpiryHours = 24L;

    public String getCredentialEncryptionKey() {
        return credentialEncryptionKey;
    }

    public void setCredentialEncryptionKey(String credentialEncryptionKey) {
        this.credentialEncryptionKey = credentialEncryptionKey;
    }

    public String getGithubApiBaseUrl() {
        return githubApiBaseUrl;
    }

    public void setGithubApiBaseUrl(String githubApiBaseUrl) {
        this.githubApiBaseUrl = githubApiBaseUrl;
    }

    public String getGithubWebBaseUrl() {
        return githubWebBaseUrl;
    }

    public void setGithubWebBaseUrl(String githubWebBaseUrl) {
        this.githubWebBaseUrl = githubWebBaseUrl;
    }

    public String getGithubAppSlug() {
        return githubAppSlug;
    }

    public void setGithubAppSlug(String githubAppSlug) {
        this.githubAppSlug = githubAppSlug;
    }

    public String getGithubWebhookSecret() {
        return githubWebhookSecret;
    }

    public void setGithubWebhookSecret(String githubWebhookSecret) {
        this.githubWebhookSecret = githubWebhookSecret;
    }

    public long getReconciliationPollIntervalMs() {
        return reconciliationPollIntervalMs;
    }

    public void setReconciliationPollIntervalMs(long reconciliationPollIntervalMs) {
        this.reconciliationPollIntervalMs = reconciliationPollIntervalMs;
    }

    public int getHttpConnectTimeoutMs() {
        return httpConnectTimeoutMs;
    }

    public void setHttpConnectTimeoutMs(int httpConnectTimeoutMs) {
        this.httpConnectTimeoutMs = httpConnectTimeoutMs;
    }

    public int getHttpReadTimeoutMs() {
        return httpReadTimeoutMs;
    }

    public void setHttpReadTimeoutMs(int httpReadTimeoutMs) {
        this.httpReadTimeoutMs = httpReadTimeoutMs;
    }

    public long getProductionApprovalExpiryHours() {
        return productionApprovalExpiryHours;
    }

    public void setProductionApprovalExpiryHours(long productionApprovalExpiryHours) {
        this.productionApprovalExpiryHours = productionApprovalExpiryHours;
    }
}
