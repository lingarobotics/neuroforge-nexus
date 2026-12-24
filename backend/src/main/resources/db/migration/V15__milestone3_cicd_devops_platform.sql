-- ============================================================================
-- NeuroForge Nexus - Milestone 3 Schema (V9): CI/CD & Engineering Operations
-- ============================================================================

CREATE TABLE cicd_provider_connections (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(150) NOT NULL UNIQUE,
    provider_type VARCHAR(40) NOT NULL CHECK (provider_type IN ('GITHUB_APP', 'JENKINS', 'SONARQUBE', 'DOCKER_REGISTRY')),
    base_url VARCHAR(500) NOT NULL,
    auth_type VARCHAR(40) NOT NULL,
    encrypted_credentials TEXT NULL,
    encrypted_webhook_secret TEXT NULL,
    username_or_app_id VARCHAR(255) NULL,
    is_private_host BOOLEAN NOT NULL DEFAULT FALSE,
    host_approved BOOLEAN NOT NULL DEFAULT FALSE,
    host_approved_by BIGINT NULL REFERENCES users(id),
    host_approved_at TIMESTAMP NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'PENDING_APPROVAL'
        CHECK (status IN ('PENDING_APPROVAL', 'ACTIVE', 'REVOKED', 'UNAVAILABLE', 'FAILED')),
    last_health_status VARCHAR(40) NOT NULL DEFAULT 'UNKNOWN'
        CHECK (last_health_status IN ('HEALTHY', 'UNHEALTHY', 'UNKNOWN')),
    last_health_checked_at TIMESTAMP NULL,
    last_health_message TEXT NULL,
    credential_rotated_at TIMESTAMP NULL,
    created_by BIGINT NOT NULL REFERENCES users(id),
    approved_by BIGINT NULL REFERENCES users(id),
    approved_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_cicd_conn_provider_status ON cicd_provider_connections(provider_type, status);

CREATE TRIGGER cicd_provider_connections_updated_at
BEFORE UPDATE ON cicd_provider_connections
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE github_app_installations (
    id BIGSERIAL PRIMARY KEY,
    connection_id BIGINT NOT NULL REFERENCES cicd_provider_connections(id),
    installation_id BIGINT NULL UNIQUE,
    account_login VARCHAR(255) NULL,
    account_type VARCHAR(50) NULL,
    repository_selection VARCHAR(30) NULL,
    state_token VARCHAR(128) NOT NULL UNIQUE,
    lifecycle_status VARCHAR(40) NOT NULL DEFAULT 'INITIATED'
        CHECK (lifecycle_status IN ('INITIATED', 'AUTHORIZED', 'PENDING_APPROVAL', 'APPROVED', 'ACTIVE', 'REVOKED', 'SUSPENDED')),
    initiated_by BIGINT NOT NULL REFERENCES users(id),
    approved_by BIGINT NULL REFERENCES users(id),
    approved_at TIMESTAMP NULL,
    revoked_by BIGINT NULL REFERENCES users(id),
    revoked_at TIMESTAMP NULL,
    permissions_snapshot JSONB NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_github_inst_status ON github_app_installations(lifecycle_status);

CREATE TRIGGER github_app_installations_updated_at
BEFORE UPDATE ON github_app_installations
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE repository_integrations (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    provider_type VARCHAR(30) NOT NULL CHECK (provider_type IN ('GITHUB', 'JENKINS_SCM')),
    github_installation_id BIGINT NULL REFERENCES github_app_installations(id),
    external_repo_id VARCHAR(128) NOT NULL,
    owner_name VARCHAR(255) NOT NULL,
    repo_name VARCHAR(255) NOT NULL,
    full_name VARCHAR(512) NOT NULL,
    html_url VARCHAR(500) NOT NULL,
    default_branch VARCHAR(200) NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'UNAVAILABLE', 'REVOKED', 'TRANSFERRED')),
    registered_by BIGINT NOT NULL REFERENCES users(id),
    responsible_employee_id BIGINT NOT NULL REFERENCES users(id),
    pm_owner_id BIGINT NOT NULL REFERENCES users(id),
    admin_supervisor_id BIGINT NULL REFERENCES users(id),
    last_reconciled_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_repo_integration_ext UNIQUE (provider_type, external_repo_id)
);

CREATE INDEX idx_repo_integration_project ON repository_integrations(project_id);
CREATE INDEX idx_repo_integration_status ON repository_integrations(status);

CREATE TRIGGER repository_integrations_updated_at
BEFORE UPDATE ON repository_integrations
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE repository_contributors (
    id BIGSERIAL PRIMARY KEY,
    repository_integration_id BIGINT NOT NULL REFERENCES repository_integrations(id),
    user_id BIGINT NOT NULL REFERENCES users(id),
    assigned_by BIGINT NOT NULL REFERENCES users(id),
    assigned_at TIMESTAMP NOT NULL DEFAULT now(),
    ended_at TIMESTAMP NULL
);

CREATE INDEX idx_repo_contrib_repo ON repository_contributors(repository_integration_id);

CREATE TABLE sonarqube_project_associations (
    id BIGSERIAL PRIMARY KEY,
    connection_id BIGINT NOT NULL REFERENCES cicd_provider_connections(id),
    project_id BIGINT NOT NULL REFERENCES projects(id),
    repository_integration_id BIGINT NOT NULL REFERENCES repository_integrations(id),
    sonar_project_key VARCHAR(255) NOT NULL,
    sonar_project_name VARCHAR(255) NOT NULL,
    discovery_mode VARCHAR(30) NOT NULL DEFAULT 'AUTOMATIC'
        CHECK (discovery_mode IN ('AUTOMATIC', 'MANUAL_VERIFIED')),
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'REVOKED', 'UNAVAILABLE')),
    associated_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_sonar_assoc UNIQUE (connection_id, sonar_project_key, repository_integration_id)
);

CREATE INDEX idx_sonar_assoc_project ON sonarqube_project_associations(project_id);

CREATE TRIGGER sonarqube_project_associations_updated_at
BEFORE UPDATE ON sonarqube_project_associations
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE container_image_repositories (
    id BIGSERIAL PRIMARY KEY,
    registry_connection_id BIGINT NOT NULL REFERENCES cicd_provider_connections(id),
    project_id BIGINT NOT NULL REFERENCES projects(id),
    repository_integration_id BIGINT NULL REFERENCES repository_integrations(id),
    image_repository VARCHAR(500) NOT NULL,
    discovery_mode VARCHAR(30) NOT NULL DEFAULT 'AUTOMATIC'
        CHECK (discovery_mode IN ('AUTOMATIC', 'MANUAL_VERIFIED')),
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'UNAVAILABLE', 'REVOKED')),
    associated_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_container_repo UNIQUE (registry_connection_id, image_repository, project_id)
);

CREATE INDEX idx_container_repo_project ON container_image_repositories(project_id);

CREATE TRIGGER container_image_repositories_updated_at
BEFORE UPDATE ON container_image_repositories
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE pipeline_configurations (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    repository_integration_id BIGINT NOT NULL REFERENCES repository_integrations(id),
    name VARCHAR(200) NOT NULL,
    execution_provider VARCHAR(30) NOT NULL CHECK (execution_provider IN ('GITHUB_ACTIONS', 'JENKINS')),
    provider_connection_id BIGINT NULL REFERENCES cicd_provider_connections(id),
    workflow_or_job_identifier VARCHAR(500) NOT NULL,
    discovery_mode VARCHAR(30) NOT NULL DEFAULT 'AUTOMATIC'
        CHECK (discovery_mode IN ('AUTOMATIC', 'MANUAL_FALLBACK')),
    branch VARCHAR(255) NOT NULL,
    folder_path VARCHAR(500) NULL,
    input_schema JSONB NULL,
    default_parameters JSONB NULL,
    quality_gate_policy VARCHAR(40) NOT NULL DEFAULT 'WARN_ONLY'
        CHECK (quality_gate_policy IN ('DISABLED', 'WARN_ONLY', 'BLOCK_ON_FAIL', 'BLOCK_ON_FAIL_OR_ERROR')),
    sonarqube_association_id BIGINT NULL REFERENCES sonarqube_project_associations(id),
    image_repository_id BIGINT NULL REFERENCES container_image_repositories(id),
    revision_number INTEGER NOT NULL DEFAULT 1,
    approval_status VARCHAR(30) NOT NULL DEFAULT 'DRAFT'
        CHECK (approval_status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'REJECTED')),
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    configured_by BIGINT NOT NULL REFERENCES users(id),
    approved_by BIGINT NULL REFERENCES users(id),
    approved_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_pipeline_project ON pipeline_configurations(project_id);
CREATE INDEX idx_pipeline_repo ON pipeline_configurations(repository_integration_id);

CREATE TRIGGER pipeline_configurations_updated_at
BEFORE UPDATE ON pipeline_configurations
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE pipeline_revisions (
    id BIGSERIAL PRIMARY KEY,
    pipeline_id BIGINT NOT NULL REFERENCES pipeline_configurations(id),
    revision_number INTEGER NOT NULL,
    branch VARCHAR(255) NOT NULL,
    workflow_or_job_identifier VARCHAR(500) NOT NULL,
    folder_path VARCHAR(500) NULL,
    input_schema JSONB NULL,
    default_parameters JSONB NULL,
    quality_gate_policy VARCHAR(40) NOT NULL,
    changed_by BIGINT NOT NULL REFERENCES users(id),
    change_summary VARCHAR(500) NULL,
    approval_status VARCHAR(30) NOT NULL,
    approved_by BIGINT NULL REFERENCES users(id),
    approved_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_pipeline_rev_pipeline ON pipeline_revisions(pipeline_id, revision_number);

CREATE TABLE cicd_builds (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    pipeline_id BIGINT NOT NULL REFERENCES pipeline_configurations(id),
    build_number INTEGER NOT NULL,
    branch VARCHAR(255) NOT NULL,
    commit_sha VARCHAR(64) NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'QUEUED'
        CHECK (status IN ('QUEUED', 'IN_PROGRESS', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'OUTCOME_UNKNOWN')),
    triggered_by BIGINT NOT NULL REFERENCES users(id),
    latest_attempt_id BIGINT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_cicd_builds_pipeline_num UNIQUE (pipeline_id, build_number)
);

CREATE INDEX idx_cicd_builds_project ON cicd_builds(project_id);
CREATE INDEX idx_cicd_builds_status ON cicd_builds(status);

CREATE TRIGGER cicd_builds_updated_at
BEFORE UPDATE ON cicd_builds
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE cicd_build_attempts (
    id BIGSERIAL PRIMARY KEY,
    build_id BIGINT NOT NULL REFERENCES cicd_builds(id),
    pipeline_id BIGINT NOT NULL REFERENCES pipeline_configurations(id),
    attempt_number INTEGER NOT NULL,
    correlation_uuid VARCHAR(64) NOT NULL UNIQUE,
    execution_provider VARCHAR(30) NOT NULL CHECK (execution_provider IN ('GITHUB_ACTIONS', 'JENKINS')),
    github_run_id BIGINT NULL,
    github_run_attempt INTEGER NULL,
    jenkins_queue_id BIGINT NULL,
    jenkins_build_number INTEGER NULL,
    jenkins_job_url VARCHAR(1000) NULL,
    provider_execution_url VARCHAR(1000) NULL,
    dispatch_status VARCHAR(40) NOT NULL DEFAULT 'PENDING_DISPATCH'
        CHECK (dispatch_status IN ('PENDING_DISPATCH', 'DISPATCHED', 'DISPATCH_UNCERTAIN', 'DISPATCH_FAILED')),
    status VARCHAR(40) NOT NULL DEFAULT 'QUEUED'
        CHECK (status IN ('QUEUED', 'IN_PROGRESS', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'OUTCOME_UNKNOWN')),
    input_parameters JSONB NULL,
    failure_reason TEXT NULL,
    started_at TIMESTAMP NULL,
    completed_at TIMESTAMP NULL,
    duration_seconds BIGINT NULL,
    triggered_by BIGINT NOT NULL REFERENCES users(id),
    recovered_by BIGINT NULL REFERENCES users(id),
    recovered_at TIMESTAMP NULL,
    last_reconciled_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_build_attempt_num UNIQUE (build_id, attempt_number)
);

CREATE INDEX idx_build_attempts_build ON cicd_build_attempts(build_id);
CREATE INDEX idx_build_attempts_status ON cicd_build_attempts(status);
CREATE INDEX idx_build_attempts_gh_run ON cicd_build_attempts(github_run_id);
CREATE INDEX idx_build_attempts_jk_queue ON cicd_build_attempts(jenkins_queue_id);

CREATE TRIGGER cicd_build_attempts_updated_at
BEFORE UPDATE ON cicd_build_attempts
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE cicd_pipeline_stages (
    id BIGSERIAL PRIMARY KEY,
    build_attempt_id BIGINT NOT NULL REFERENCES cicd_build_attempts(id),
    stage_name VARCHAR(150) NOT NULL,
    stage_order INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(40) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'IN_PROGRESS', 'SUCCEEDED', 'FAILED', 'SKIPPED', 'CANCELLED', 'UNKNOWN')),
    started_at TIMESTAMP NULL,
    completed_at TIMESTAMP NULL,
    duration_seconds BIGINT NULL,
    error_message TEXT NULL
);

CREATE INDEX idx_cicd_stages_attempt ON cicd_pipeline_stages(build_attempt_id);

CREATE TABLE cicd_webhook_events (
    id BIGSERIAL PRIMARY KEY,
    provider_type VARCHAR(30) NOT NULL CHECK (provider_type IN ('GITHUB_ACTIONS', 'JENKINS', 'SONARQUBE', 'DOCKER_REGISTRY')),
    delivery_id VARCHAR(255) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    signature_valid BOOLEAN NOT NULL,
    processing_status VARCHAR(40) NOT NULL DEFAULT 'RECEIVED'
        CHECK (processing_status IN ('RECEIVED', 'PROCESSED', 'IGNORED', 'REJECTED', 'FAILED')),
    correlation_uuid VARCHAR(64) NULL,
    build_attempt_id BIGINT NULL REFERENCES cicd_build_attempts(id),
    payload JSONB NOT NULL,
    processing_note TEXT NULL,
    received_at TIMESTAMP NOT NULL DEFAULT now(),
    processed_at TIMESTAMP NULL,
    CONSTRAINT uq_cicd_webhook_delivery UNIQUE (provider_type, delivery_id)
);

CREATE INDEX idx_cicd_webhook_status ON cicd_webhook_events(processing_status);

CREATE TABLE sonarqube_analyses (
    id BIGSERIAL PRIMARY KEY,
    association_id BIGINT NOT NULL REFERENCES sonarqube_project_associations(id),
    build_attempt_id BIGINT NOT NULL REFERENCES cicd_build_attempts(id),
    ce_task_id VARCHAR(128) NULL,
    analysis_id VARCHAR(128) NULL,
    lifecycle_status VARCHAR(30) NOT NULL DEFAULT 'NOT_STARTED'
        CHECK (lifecycle_status IN ('NOT_STARTED', 'PENDING', 'COMPLETED', 'FAILED', 'ERRORED', 'UNKNOWN')),
    quality_gate_status VARCHAR(30) NOT NULL DEFAULT 'UNKNOWN'
        CHECK (quality_gate_status IN ('PASSED', 'FAILED', 'ERROR', 'UNKNOWN')),
    bugs INTEGER NULL,
    vulnerabilities INTEGER NULL,
    code_smells INTEGER NULL,
    coverage NUMERIC(6,2) NULL,
    duplicated_lines_density NUMERIC(6,2) NULL,
    maintainability_rating VARCHAR(20) NULL,
    raw_metrics JSONB NULL,
    error_message TEXT NULL,
    analyzed_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_sonar_analyses_attempt ON sonarqube_analyses(build_attempt_id);
CREATE INDEX idx_sonar_analyses_assoc ON sonarqube_analyses(association_id);

CREATE TRIGGER sonarqube_analyses_updated_at
BEFORE UPDATE ON sonarqube_analyses
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE container_images (
    id BIGSERIAL PRIMARY KEY,
    image_repository_id BIGINT NOT NULL REFERENCES container_image_repositories(id),
    build_attempt_id BIGINT NULL REFERENCES cicd_build_attempts(id),
    pipeline_id BIGINT NULL REFERENCES pipeline_configurations(id),
    project_id BIGINT NOT NULL REFERENCES projects(id),
    digest VARCHAR(128) NOT NULL,
    tag VARCHAR(255) NULL,
    media_type VARCHAR(255) NULL,
    size_bytes BIGINT NULL,
    os VARCHAR(100) NULL,
    architecture VARCHAR(100) NULL,
    labels JSONB NULL,
    digest_verified BOOLEAN NOT NULL DEFAULT FALSE,
    availability_status VARCHAR(30) NOT NULL DEFAULT 'AVAILABLE'
        CHECK (availability_status IN ('AVAILABLE', 'UNAVAILABLE', 'UNVERIFIED')),
    published_at TIMESTAMP NULL,
    discovered_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_container_image_digest UNIQUE (image_repository_id, digest)
);

CREATE INDEX idx_container_images_project ON container_images(project_id);
CREATE INDEX idx_container_images_attempt ON container_images(build_attempt_id);

CREATE TABLE cicd_environments (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    name VARCHAR(40) NOT NULL CHECK (name IN ('DEVELOPMENT', 'TESTING', 'STAGING', 'PRODUCTION')),
    deployment_target_url VARCHAR(500) NULL,
    deployment_mechanism VARCHAR(40) NOT NULL DEFAULT 'PIPELINE_DISPATCH'
        CHECK (deployment_mechanism IN ('GITHUB_ACTIONS', 'JENKINS', 'PIPELINE_DISPATCH', 'MANUAL_VERIFIED')),
    requires_approval BOOLEAN NOT NULL DEFAULT FALSE,
    requires_provider_protection BOOLEAN NOT NULL DEFAULT FALSE,
    enforce_quality_gate BOOLEAN NOT NULL DEFAULT TRUE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_cicd_env_project_name UNIQUE (project_id, name)
);

CREATE TRIGGER cicd_environments_updated_at
BEFORE UPDATE ON cicd_environments
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE cicd_deployments (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    environment_id BIGINT NOT NULL REFERENCES cicd_environments(id),
    pipeline_id BIGINT NOT NULL REFERENCES pipeline_configurations(id),
    build_attempt_id BIGINT NOT NULL REFERENCES cicd_build_attempts(id),
    container_image_id BIGINT NULL REFERENCES container_images(id),
    intended_digest VARCHAR(128) NULL,
    reported_deployed_digest VARCHAR(128) NULL,
    digest_verified BOOLEAN NOT NULL DEFAULT FALSE,
    version_label VARCHAR(100) NOT NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'PENDING_APPROVAL'
        CHECK (status IN ('PENDING_APPROVAL', 'APPROVED', 'IN_PROGRESS', 'SUCCEEDED', 'FAILED', 'UNVERIFIED', 'CANCELLED', 'ROLLED_BACK')),
    provider_execution_id VARCHAR(255) NULL,
    provider_execution_url VARCHAR(1000) NULL,
    failure_reason TEXT NULL,
    initiated_by BIGINT NOT NULL REFERENCES users(id),
    deployed_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_cicd_deployments_project ON cicd_deployments(project_id);
CREATE INDEX idx_cicd_deployments_env ON cicd_deployments(environment_id);

CREATE TRIGGER cicd_deployments_updated_at
BEFORE UPDATE ON cicd_deployments
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE deployment_approvals (
    id BIGSERIAL PRIMARY KEY,
    deployment_id BIGINT NOT NULL REFERENCES cicd_deployments(id),
    approver_id BIGINT NULL REFERENCES users(id),
    decision VARCHAR(30) NOT NULL DEFAULT 'PENDING'
        CHECK (decision IN ('PENDING', 'APPROVED', 'REJECTED', 'EXPIRED', 'CANCELLED', 'SUPERSEDED')),
    provider_protection_verified BOOLEAN NOT NULL DEFAULT FALSE,
    comment TEXT NULL,
    expires_at TIMESTAMP NOT NULL,
    decided_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_deploy_approvals_deployment ON deployment_approvals(deployment_id);

CREATE TABLE cicd_releases (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    pipeline_id BIGINT NOT NULL REFERENCES pipeline_configurations(id),
    build_id BIGINT NOT NULL REFERENCES cicd_builds(id),
    build_attempt_id BIGINT NOT NULL REFERENCES cicd_build_attempts(id),
    sonarqube_analysis_id BIGINT NULL REFERENCES sonarqube_analyses(id),
    container_image_id BIGINT NULL REFERENCES container_images(id),
    deployment_id BIGINT NOT NULL REFERENCES cicd_deployments(id),
    version VARCHAR(100) NOT NULL,
    release_notes TEXT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'RELEASED'
        CHECK (status IN ('RELEASED', 'ROLLED_BACK', 'FAILED', 'SUPERSEDED')),
    released_by BIGINT NOT NULL REFERENCES users(id),
    released_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_cicd_release_project_version UNIQUE (project_id, version)
);

CREATE INDEX idx_cicd_releases_project ON cicd_releases(project_id);

CREATE TABLE cicd_rollbacks (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    environment_id BIGINT NOT NULL REFERENCES cicd_environments(id),
    failed_deployment_id BIGINT NOT NULL REFERENCES cicd_deployments(id),
    target_release_id BIGINT NOT NULL REFERENCES cicd_releases(id),
    target_deployment_id BIGINT NOT NULL REFERENCES cicd_deployments(id),
    restored_image_id BIGINT NULL REFERENCES container_images(id),
    target_digest VARCHAR(128) NULL,
    verified_restored_digest VARCHAR(128) NULL,
    digest_verified BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(40) NOT NULL DEFAULT 'INITIATED'
        CHECK (status IN ('INITIATED', 'IN_PROGRESS', 'SUCCEEDED', 'FAILED', 'UNVERIFIED')),
    reason TEXT NOT NULL,
    failure_reason TEXT NULL,
    initiated_by BIGINT NOT NULL REFERENCES users(id),
    authorized_by BIGINT NULL REFERENCES users(id),
    provider_execution_id VARCHAR(255) NULL,
    completed_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_cicd_rollbacks_project ON cicd_rollbacks(project_id);
