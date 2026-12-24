package com.neuroforge.nexus.cicd.domain;

public final class CicdEnums {
    private CicdEnums() {
    }

    public enum ProviderType {
        GITHUB_APP, JENKINS, SONARQUBE, DOCKER_REGISTRY
    }

    public enum ConnectionStatus {
        PENDING_APPROVAL, ACTIVE, REVOKED, UNAVAILABLE, FAILED
    }

    public enum HealthStatus {
        HEALTHY, UNHEALTHY, UNKNOWN
    }

    public enum GitHubInstallationStatus {
        INITIATED, AUTHORIZED, PENDING_APPROVAL, APPROVED, ACTIVE, REVOKED, SUSPENDED
    }

    public enum RepositoryProviderType {
        GITHUB, JENKINS_SCM
    }

    public enum RepositoryStatus {
        ACTIVE, UNAVAILABLE, REVOKED, TRANSFERRED
    }

    public enum DiscoveryMode {
        AUTOMATIC, MANUAL_VERIFIED, MANUAL_FALLBACK
    }

    public enum AssociationStatus {
        ACTIVE, REVOKED, UNAVAILABLE
    }

    public enum ExecutionProvider {
        GITHUB_ACTIONS, JENKINS
    }

    public enum QualityGatePolicy {
        DISABLED, WARN_ONLY, BLOCK_ON_FAIL, BLOCK_ON_FAIL_OR_ERROR
    }

    public enum PipelineApprovalStatus {
        DRAFT, PENDING_APPROVAL, APPROVED, REJECTED
    }

    public enum DispatchStatus {
        PENDING_DISPATCH, DISPATCHED, DISPATCH_UNCERTAIN, DISPATCH_FAILED
    }

    public enum BuildStatus {
        QUEUED, IN_PROGRESS, SUCCEEDED, FAILED, CANCELLED, OUTCOME_UNKNOWN
    }

    public enum StageStatus {
        PENDING, IN_PROGRESS, SUCCEEDED, FAILED, SKIPPED, CANCELLED, UNKNOWN
    }

    public enum WebhookProviderType {
        GITHUB_ACTIONS, JENKINS, SONARQUBE, DOCKER_REGISTRY
    }

    public enum WebhookProcessingStatus {
        RECEIVED, PROCESSED, IGNORED, REJECTED, FAILED
    }

    public enum AnalysisLifecycleStatus {
        NOT_STARTED, PENDING, COMPLETED, FAILED, ERRORED, UNKNOWN
    }

    public enum QualityGateStatus {
        PASSED, FAILED, ERROR, UNKNOWN
    }

    public enum ImageAvailabilityStatus {
        AVAILABLE, UNAVAILABLE, UNVERIFIED
    }

    public enum EnvironmentName {
        DEVELOPMENT, TESTING, STAGING, PRODUCTION
    }

    public enum DeploymentMechanism {
        GITHUB_ACTIONS, JENKINS, PIPELINE_DISPATCH, MANUAL_VERIFIED
    }

    public enum DeploymentStatus {
        PENDING_APPROVAL, APPROVED, IN_PROGRESS, SUCCEEDED, FAILED, UNVERIFIED, CANCELLED, ROLLED_BACK
    }

    public enum ApprovalDecision {
        PENDING, APPROVED, REJECTED, EXPIRED, CANCELLED, SUPERSEDED
    }

    public enum ReleaseStatus {
        RELEASED, ROLLED_BACK, FAILED, SUPERSEDED
    }

    public enum RollbackStatus {
        INITIATED, IN_PROGRESS, SUCCEEDED, FAILED, UNVERIFIED
    }
}
