-- Milestone 3+: Standalone Code Analysis runs & Docker Engine connections
-- Preserves V1-V15 completely.

CREATE TABLE code_analysis_runs (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    association_id BIGINT NOT NULL REFERENCES sonarqube_project_associations(id),
    repository_integration_id BIGINT NOT NULL REFERENCES repository_integrations(id),
    branch VARCHAR(255) NOT NULL,
    commit_sha VARCHAR(64) NULL,
    analysis_config JSONB NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'QUEUED'
        CHECK (status IN ('QUEUED', 'RUNNING', 'SUBMITTED', 'COMPLETED', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
    runner_job_id VARCHAR(128) NULL,
    ce_task_id VARCHAR(128) NULL,
    analysis_id VARCHAR(128) NULL,
    failure_category VARCHAR(60) NULL,
    failure_message TEXT NULL,
    initiated_by BIGINT NOT NULL REFERENCES users(id),
    started_at TIMESTAMP NULL,
    completed_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_code_analysis_runs_project ON code_analysis_runs(project_id);
CREATE INDEX idx_code_analysis_runs_assoc ON code_analysis_runs(association_id);
CREATE INDEX idx_code_analysis_runs_status ON code_analysis_runs(status);

CREATE TRIGGER code_analysis_runs_updated_at
BEFORE UPDATE ON code_analysis_runs
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

ALTER TABLE sonarqube_analyses ALTER COLUMN build_attempt_id DROP NOT NULL;
ALTER TABLE sonarqube_analyses ADD COLUMN code_analysis_run_id BIGINT NULL REFERENCES code_analysis_runs(id);
ALTER TABLE sonarqube_analyses ADD COLUMN trigger_source VARCHAR(30) NOT NULL DEFAULT 'CICD_BUILD'
    CHECK (trigger_source IN ('CICD_BUILD', 'STANDALONE'));
ALTER TABLE sonarqube_analyses ADD CONSTRAINT chk_sonar_analysis_origin
    CHECK ((build_attempt_id IS NOT NULL AND code_analysis_run_id IS NULL)
        OR (build_attempt_id IS NULL AND code_analysis_run_id IS NOT NULL));

CREATE INDEX idx_sonar_analyses_run ON sonarqube_analyses(code_analysis_run_id);

CREATE TABLE docker_engine_connections (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(150) NOT NULL UNIQUE,
    endpoint_url VARCHAR(500) NOT NULL,
    connection_type VARCHAR(40) NOT NULL
        CHECK (connection_type IN ('REMOTE_TLS', 'ISOLATED_RUNNER', 'LOCAL_TCP')),
    tls_enabled BOOLEAN NOT NULL DEFAULT true,
    encrypted_ca_cert TEXT NULL,
    encrypted_client_cert TEXT NULL,
    encrypted_client_key TEXT NULL,
    private_host BOOLEAN NOT NULL DEFAULT false,
    host_approved BOOLEAN NOT NULL DEFAULT false,
    host_approved_by BIGINT NULL REFERENCES users(id),
    host_approved_at TIMESTAMP NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'PENDING_APPROVAL'
        CHECK (status IN ('PENDING_APPROVAL', 'ACTIVE', 'REVOKED', 'UNAVAILABLE', 'FAILED')),
    last_health_status VARCHAR(40) NOT NULL DEFAULT 'UNKNOWN'
        CHECK (last_health_status IN ('HEALTHY', 'UNHEALTHY', 'UNKNOWN')),
    last_health_message TEXT NULL,
    last_health_checked_at TIMESTAMP NULL,
    engine_version VARCHAR(100) NULL,
    created_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_docker_engine_connections_status ON docker_engine_connections(status);

CREATE TRIGGER docker_engine_connections_updated_at
BEFORE UPDATE ON docker_engine_connections
FOR EACH ROW EXECUTE FUNCTION update_updated_at();
