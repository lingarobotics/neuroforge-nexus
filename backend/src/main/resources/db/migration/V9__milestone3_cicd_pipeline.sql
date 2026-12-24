-- Milestone 3: CI/CD Pipeline Management Module
-- Additive schema only. Does not modify V1-V8 tables.

CREATE TABLE ci_provider_connections (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL UNIQUE,
    provider_type VARCHAR(32) NOT NULL CHECK (provider_type IN ('GITHUB', 'JENKINS', 'SONARQUBE', 'DOCKER_REGISTRY')),
    base_url VARCHAR(500) NOT NULL,
    encrypted_credentials TEXT,
    credential_key_version VARCHAR(32),
    auth_username VARCHAR(150),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    health_status VARCHAR(32) NOT NULL DEFAULT 'NOT_CONFIGURED'
        CHECK (health_status IN ('CONNECTED', 'NOT_CONFIGURED', 'UNAVAILABLE', 'AUTH_FAILED', 'PERMISSION_INSUFFICIENT', 'INCOMPLETE')),
    last_health_check_at TIMESTAMPTZ,
    last_health_message VARCHAR(500),
    created_by_user_id BIGINT REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE project_repositories (
    id UUID PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    name VARCHAR(150) NOT NULL,
    owner_name VARCHAR(150) NOT NULL,
    repo_name VARCHAR(150) NOT NULL,
    repository_url VARCHAR(500) NOT NULL UNIQUE,
    default_branch VARCHAR(120) NOT NULL DEFAULT 'main',
    ci_provider VARCHAR(32) NOT NULL CHECK (ci_provider IN ('JENKINS', 'GITHUB_ACTIONS')),
    provider_connection_id UUID REFERENCES ci_provider_connections(id),
    sonarqube_connection_id UUID REFERENCES ci_provider_connections(id),
    sonarqube_project_key VARCHAR(200),
    registry_connection_id UUID REFERENCES ci_provider_connections(id),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    integration_health VARCHAR(32) NOT NULL DEFAULT 'NOT_CONFIGURED'
        CHECK (integration_health IN ('CONNECTED', 'NOT_CONFIGURED', 'UNAVAILABLE', 'AUTH_FAILED', 'PERMISSION_INSUFFICIENT', 'INCOMPLETE')),
    last_synced_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_repo_provider_identity UNIQUE (ci_provider, owner_name, repo_name)
);

CREATE INDEX idx_project_repositories_project ON project_repositories(project_id);

CREATE TABLE ci_pipelines (
    id UUID PRIMARY KEY,
    repository_id UUID NOT NULL REFERENCES project_repositories(id) ON DELETE CASCADE,
    name VARCHAR(150) NOT NULL,
    provider VARCHAR(32) NOT NULL CHECK (provider IN ('JENKINS', 'GITHUB_ACTIONS')),
    external_pipeline_ref VARCHAR(300) NOT NULL,
    branch_pattern VARCHAR(120) NOT NULL DEFAULT 'main',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    supports_trigger BOOLEAN NOT NULL DEFAULT TRUE,
    supports_cancel BOOLEAN NOT NULL DEFAULT TRUE,
    supports_rerun BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_pipeline_repo_ref UNIQUE (repository_id, external_pipeline_ref)
);

CREATE INDEX idx_ci_pipelines_repo ON ci_pipelines(repository_id);

CREATE TABLE ci_builds (
    id UUID PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    repository_id UUID NOT NULL REFERENCES project_repositories(id) ON DELETE CASCADE,
    pipeline_id UUID NOT NULL REFERENCES ci_pipelines(id) ON DELETE CASCADE,
    provider VARCHAR(32) NOT NULL CHECK (provider IN ('JENKINS', 'GITHUB_ACTIONS')),
    provider_execution_id VARCHAR(200) NOT NULL,
    build_number VARCHAR(64),
    branch VARCHAR(150) NOT NULL,
    commit_sha VARCHAR(64),
    trigger_type VARCHAR(32) NOT NULL CHECK (trigger_type IN ('MANUAL', 'WEBHOOK', 'RECONCILIATION', 'ROLLBACK')),
    triggered_by_user_id BIGINT REFERENCES users(id),
    status VARCHAR(32) NOT NULL CHECK (status IN ('QUEUED', 'PENDING', 'RUNNING', 'SUCCESS', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'UNKNOWN')),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    duration_ms BIGINT,
    provider_execution_url VARCHAR(500),
    failure_summary VARCHAR(1000),
    metadata_json TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_build_provider_exec UNIQUE (repository_id, provider, provider_execution_id)
);

CREATE INDEX idx_ci_builds_project ON ci_builds(project_id);
CREATE INDEX idx_ci_builds_repo ON ci_builds(repository_id);
CREATE INDEX idx_ci_builds_status ON ci_builds(status);

CREATE TABLE ci_pipeline_stages (
    id UUID PRIMARY KEY,
    build_id UUID NOT NULL REFERENCES ci_builds(id) ON DELETE CASCADE,
    stage_name VARCHAR(150) NOT NULL,
    stage_order INT NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL CHECK (status IN ('QUEUED', 'PENDING', 'RUNNING', 'SUCCESS', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'SKIPPED', 'UNKNOWN')),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    duration_ms BIGINT,
    error_summary VARCHAR(1000),
    provider_stage_ref VARCHAR(200)
);

CREATE INDEX idx_ci_stages_build ON ci_pipeline_stages(build_id);

CREATE TABLE ci_test_results (
    id UUID PRIMARY KEY,
    build_id UUID NOT NULL UNIQUE REFERENCES ci_builds(id) ON DELETE CASCADE,
    available BOOLEAN NOT NULL DEFAULT FALSE,
    total_tests INT NOT NULL DEFAULT 0,
    passed_tests INT NOT NULL DEFAULT 0,
    failed_tests INT NOT NULL DEFAULT 0,
    skipped_tests INT NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'UNAVAILABLE' CHECK (status IN ('PASSED', 'FAILED', 'UNAVAILABLE')),
    report_url VARCHAR(500),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE ci_quality_analyses (
    id UUID PRIMARY KEY,
    repository_id UUID NOT NULL REFERENCES project_repositories(id) ON DELETE CASCADE,
    build_id UUID REFERENCES ci_builds(id) ON DELETE SET NULL,
    sonarqube_project_key VARCHAR(200) NOT NULL,
    quality_gate_status VARCHAR(32) NOT NULL CHECK (quality_gate_status IN ('OK', 'WARN', 'ERROR', 'NONE', 'UNAVAILABLE')),
    bugs INT,
    vulnerabilities INT,
    code_smells INT,
    coverage_pct DOUBLE PRECISION,
    duplications_pct DOUBLE PRECISION,
    analysis_url VARCHAR(500),
    analyzed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_ci_quality_repo ON ci_quality_analyses(repository_id);

CREATE TABLE ci_container_images (
    id UUID PRIMARY KEY,
    repository_id UUID NOT NULL REFERENCES project_repositories(id) ON DELETE CASCADE,
    build_id UUID REFERENCES ci_builds(id) ON DELETE SET NULL,
    registry_url VARCHAR(300) NOT NULL,
    image_name VARCHAR(200) NOT NULL,
    image_tag VARCHAR(120) NOT NULL,
    image_digest VARCHAR(128),
    commit_sha VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_image_ref UNIQUE (registry_url, image_name, image_tag, image_digest)
);

CREATE INDEX idx_ci_images_repo ON ci_container_images(repository_id);

CREATE TABLE ci_deployment_environments (
    id UUID PRIMARY KEY,
    environment_name VARCHAR(32) NOT NULL UNIQUE CHECK (environment_name IN ('DEVELOPMENT', 'TESTING', 'STAGING', 'PRODUCTION')),
    target_host VARCHAR(300),
    description VARCHAR(300),
    requires_approval BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO ci_deployment_environments (id, environment_name, description, requires_approval) VALUES
    ('11111111-1111-1111-1111-111111111101', 'DEVELOPMENT', 'Development VM / Docker Host', FALSE),
    ('11111111-1111-1111-1111-111111111102', 'TESTING', 'Testing VM / Docker Host', FALSE),
    ('11111111-1111-1111-1111-111111111103', 'STAGING', 'Staging VM / Docker Host', FALSE),
    ('11111111-1111-1111-1111-111111111104', 'PRODUCTION', 'Production VM / Docker Host', TRUE);

CREATE TABLE ci_deployments (
    id UUID PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    repository_id UUID NOT NULL REFERENCES project_repositories(id) ON DELETE CASCADE,
    pipeline_id UUID NOT NULL REFERENCES ci_pipelines(id) ON DELETE CASCADE,
    build_id UUID REFERENCES ci_builds(id) ON DELETE SET NULL,
    image_id UUID REFERENCES ci_container_images(id) ON DELETE SET NULL,
    image_digest VARCHAR(128),
    environment_name VARCHAR(32) NOT NULL CHECK (environment_name IN ('DEVELOPMENT', 'TESTING', 'STAGING', 'PRODUCTION')),
    deployment_provider VARCHAR(32) NOT NULL CHECK (deployment_provider IN ('JENKINS', 'GITHUB_ACTIONS')),
    provider_execution_id VARCHAR(200),
    status VARCHAR(32) NOT NULL CHECK (status IN ('QUEUED', 'IN_PROGRESS', 'SUCCESS', 'FAILED', 'CANCELLED', 'ROLLED_BACK')),
    triggered_by_user_id BIGINT REFERENCES users(id),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    deployment_url VARCHAR(500),
    failure_details VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_ci_deployments_project ON ci_deployments(project_id);
CREATE INDEX idx_ci_deployments_env ON ci_deployments(environment_name);

CREATE TABLE ci_releases (
    id UUID PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    repository_id UUID NOT NULL REFERENCES project_repositories(id) ON DELETE CASCADE,
    build_id UUID REFERENCES ci_builds(id) ON DELETE SET NULL,
    deployment_id UUID REFERENCES ci_deployments(id) ON DELETE SET NULL,
    commit_sha VARCHAR(64),
    image_version VARCHAR(200),
    image_digest VARCHAR(128),
    environment_name VARCHAR(32) NOT NULL CHECK (environment_name IN ('DEVELOPMENT', 'TESTING', 'STAGING', 'PRODUCTION')),
    release_version VARCHAR(100) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('PENDING', 'RELEASED', 'FAILED', 'ROLLED_BACK')),
    release_notes TEXT,
    created_by_user_id BIGINT REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_release_deployment UNIQUE (deployment_id)
);

CREATE TABLE ci_rollback_history (
    id UUID PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    repository_id UUID NOT NULL REFERENCES project_repositories(id) ON DELETE CASCADE,
    rollback_type VARCHAR(32) NOT NULL CHECK (rollback_type IN ('DOCKER_DEPLOYMENT', 'GIT_REVERT')),
    environment_name VARCHAR(32) CHECK (environment_name IN ('DEVELOPMENT', 'TESTING', 'STAGING', 'PRODUCTION')),
    source_deployment_id UUID REFERENCES ci_deployments(id) ON DELETE SET NULL,
    target_deployment_id UUID REFERENCES ci_deployments(id) ON DELETE SET NULL,
    target_image_digest VARCHAR(128),
    target_commit_sha VARCHAR(64),
    revert_commit_sha VARCHAR(64),
    triggered_build_id UUID REFERENCES ci_builds(id) ON DELETE SET NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('INITIATED', 'IN_PROGRESS', 'SUCCESS', 'FAILED')),
    reason VARCHAR(500),
    actor_user_id BIGINT REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ
);

CREATE TABLE ci_webhook_events (
    id UUID PRIMARY KEY,
    provider VARCHAR(32) NOT NULL CHECK (provider IN ('GITHUB', 'JENKINS')),
    provider_event_id VARCHAR(200) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    payload_json TEXT NOT NULL,
    signature_valid BOOLEAN NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PROCESSING', 'PROCESSED', 'FAILED')),
    retry_count INT NOT NULL DEFAULT 0,
    last_error VARCHAR(1000),
    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    processed_at TIMESTAMPTZ,
    CONSTRAINT uq_webhook_provider_event UNIQUE (provider, provider_event_id)
);

CREATE INDEX idx_ci_webhook_status ON ci_webhook_events(status);
