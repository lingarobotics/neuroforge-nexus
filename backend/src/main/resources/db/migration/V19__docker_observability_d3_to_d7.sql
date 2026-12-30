-- D3-D7: Multi-Engine inventory, resource metrics, lifecycle events, image provenance,
-- build-timing evidence, -- Milestone 3 availability/readiness metadata.

CREATE TABLE docker_engine_incarnations (
    id BIGSERIAL PRIMARY KEY,
    engine_connection_id BIGINT NOT NULL REFERENCES docker_engine_connections(id) ON DELETE CASCADE,
    daemon_id VARCHAR(128) NOT NULL,
    generation BIGINT NOT NULL,
    first_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    retired_at TIMESTAMPTZ,
    identity_status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE'
        CHECK (identity_status IN ('ACTIVE', 'RETIRED', 'IDENTITY_CHANGED')),
    UNIQUE (engine_connection_id, generation)
);

CREATE TABLE docker_collection_runs (
    id BIGSERIAL PRIMARY KEY,
    engine_connection_id BIGINT NOT NULL REFERENCES docker_engine_connections(id) ON DELETE CASCADE,
    engine_incarnation_id BIGINT REFERENCES docker_engine_incarnations(id) ON DELETE SET NULL,
    collection_type VARCHAR(32) NOT NULL CHECK (collection_type IN ('INVENTORY', 'STATS', 'EVENTS', 'DISK_USAGE')),
    configuration_generation BIGINT NOT NULL DEFAULT 1,
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    status VARCHAR(24) NOT NULL CHECK (status IN ('RUNNING', 'SUCCEEDED', 'PARTIAL', 'FAILED', 'SKIPPED', 'CANCELLED')),
    duration_ms BIGINT,
    items_requested INT NOT NULL DEFAULT 0,
    items_observed INT NOT NULL DEFAULT 0,
    items_failed INT NOT NULL DEFAULT 0,
    failure_category VARCHAR(64),
    safe_failure_message VARCHAR(500),
    correlation_id VARCHAR(64)
);
CREATE INDEX idx_docker_collection_runs_conn ON docker_collection_runs(engine_connection_id, started_at DESC);

CREATE TABLE docker_collection_leases (
    engine_connection_id BIGINT NOT NULL REFERENCES docker_engine_connections(id) ON DELETE CASCADE,
    collection_type VARCHAR(32) NOT NULL,
    lease_owner VARCHAR(128),
    lease_until TIMESTAMPTZ,
    lease_generation BIGINT NOT NULL DEFAULT 1,
    next_due_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (engine_connection_id, collection_type)
);
CREATE INDEX idx_docker_collection_leases_due ON docker_collection_leases(next_due_at, lease_until);

CREATE TABLE docker_containers (
    id BIGSERIAL PRIMARY KEY,
    engine_incarnation_id BIGINT NOT NULL REFERENCES docker_engine_incarnations(id) ON DELETE CASCADE,
    docker_container_id VARCHAR(128) NOT NULL,
    name VARCHAR(255),
    local_image_id VARCHAR(128),
    original_image_reference VARCHAR(500),
    state VARCHAR(32) NOT NULL,
    health_status VARCHAR(32),
    created_at TIMESTAMPTZ,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    restart_count INT NOT NULL DEFAULT 0,
    ports_json JSONB,
    mounts_json JSONB,
    labels_json JSONB,
    first_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    missing_since TIMESTAMPTZ,
    removed_at TIMESTAMPTZ,
    last_complete_scan_id BIGINT REFERENCES docker_collection_runs(id) ON DELETE SET NULL,
    UNIQUE (engine_incarnation_id, docker_container_id)
);
CREATE INDEX idx_docker_containers_state ON docker_containers(engine_incarnation_id, state, last_seen_at DESC);
CREATE INDEX idx_docker_containers_name ON docker_containers(engine_incarnation_id, name);

CREATE TABLE docker_local_images (
    id BIGSERIAL PRIMARY KEY,
    engine_incarnation_id BIGINT NOT NULL REFERENCES docker_engine_incarnations(id) ON DELETE CASCADE,
    docker_image_id VARCHAR(128) NOT NULL,
    repo_tags_json JSONB,
    repo_digests_json JSONB,
    created_at TIMESTAMPTZ,
    size_bytes BIGINT,
    architecture VARCHAR(64),
    operating_system VARCHAR(64),
    parent_image_id VARCHAR(128),
    config_digest VARCHAR(128),
    first_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    missing_since TIMESTAMPTZ,
    removed_at TIMESTAMPTZ,
    UNIQUE (engine_incarnation_id, docker_image_id)
);
CREATE INDEX idx_docker_local_images_seen ON docker_local_images(engine_incarnation_id, last_seen_at DESC);

CREATE TABLE docker_container_executions (
    id BIGSERIAL PRIMARY KEY,
    container_id BIGINT NOT NULL REFERENCES docker_containers(id) ON DELETE CASCADE,
    execution_sequence INT NOT NULL,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    restart_count INT NOT NULL DEFAULT 0,
    termination_reason VARCHAR(128),
    UNIQUE (container_id, execution_sequence)
);

CREATE TABLE docker_container_metric_samples (
    id BIGSERIAL PRIMARY KEY,
    execution_id BIGINT NOT NULL REFERENCES docker_container_executions(id) ON DELETE CASCADE,
    sampled_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    cpu_total_ns BIGINT,
    system_cpu_total_ns BIGINT,
    online_cpus INT,
    cpu_percent DOUBLE PRECISION,
    memory_usage_bytes BIGINT,
    memory_working_set_bytes BIGINT,
    memory_limit_bytes BIGINT,
    memory_percent DOUBLE PRECISION,
    network_rx_bytes BIGINT,
    network_tx_bytes BIGINT,
    network_rx_bytes_per_second DOUBLE PRECISION,
    network_tx_bytes_per_second DOUBLE PRECISION,
    block_read_bytes BIGINT,
    block_write_bytes BIGINT,
    block_read_bytes_per_second DOUBLE PRECISION,
    block_write_bytes_per_second DOUBLE PRECISION,
    sample_quality VARCHAR(16) NOT NULL CHECK (sample_quality IN ('VALID', 'PARTIAL', 'RESET', 'GAP')),
    collection_run_id BIGINT REFERENCES docker_collection_runs(id) ON DELETE SET NULL,
    UNIQUE (execution_id, sampled_at)
);
CREATE INDEX idx_docker_container_metrics_ts ON docker_container_metric_samples(execution_id, sampled_at DESC);

CREATE TABLE docker_engine_metric_samples (
    id BIGSERIAL PRIMARY KEY,
    engine_incarnation_id BIGINT NOT NULL REFERENCES docker_engine_incarnations(id) ON DELETE CASCADE,
    sampled_at TIMESTAMPTZ NOT NULL,
    containers_total INT NOT NULL DEFAULT 0,
    containers_running INT NOT NULL DEFAULT 0,
    containers_stopped INT NOT NULL DEFAULT 0,
    containers_paused INT NOT NULL DEFAULT 0,
    images_total INT NOT NULL DEFAULT 0,
    images_size_bytes BIGINT,
    collection_latency_ms BIGINT,
    collection_complete BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE INDEX idx_docker_engine_metrics_ts ON docker_engine_metric_samples(engine_incarnation_id, sampled_at DESC);

CREATE TABLE docker_lifecycle_events (
    id BIGSERIAL PRIMARY KEY,
    engine_incarnation_id BIGINT NOT NULL REFERENCES docker_engine_incarnations(id) ON DELETE CASCADE,
    event_time TIMESTAMPTZ NOT NULL,
    event_time_nano BIGINT,
    resource_type VARCHAR(32) NOT NULL,
    resource_id VARCHAR(128) NOT NULL,
    action VARCHAR(64) NOT NULL,
    event_fingerprint VARCHAR(128) NOT NULL,
    sanitized_attributes JSONB,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (engine_incarnation_id, event_fingerprint)
);
CREATE INDEX idx_docker_events_resource ON docker_lifecycle_events(engine_incarnation_id, resource_id, event_time DESC);

CREATE TABLE docker_image_artifact_links (
    id BIGSERIAL PRIMARY KEY,
    local_image_id BIGINT NOT NULL REFERENCES docker_local_images(id) ON DELETE CASCADE,
    container_image_id BIGINT NOT NULL REFERENCES container_images(id) ON DELETE CASCADE,
    observed_repository_digest VARCHAR(128),
    platform_manifest_digest VARCHAR(128),
    config_digest VARCHAR(128),
    match_method VARCHAR(32) NOT NULL CHECK (match_method IN ('REPO_DIGEST', 'MANIFEST_INDEX', 'CONFIG_DIGEST', 'LABEL_ONLY')),
    verification_status VARCHAR(32) NOT NULL CHECK (verification_status IN ('VERIFIED', 'SUPPORTED_BY_METADATA', 'AMBIGUOUS', 'UNVERIFIED', 'UNAVAILABLE', 'MISMATCH')),
    verified_at TIMESTAMPTZ,
    UNIQUE (local_image_id, container_image_id, match_method)
);
CREATE INDEX idx_docker_artifact_links_img ON docker_image_artifact_links(container_image_id, verification_status);

CREATE TABLE cicd_image_build_evidence (
    id BIGSERIAL PRIMARY KEY,
    attempt_id BIGINT NOT NULL REFERENCES cicd_build_attempts(id) ON DELETE CASCADE,
    repository_id BIGINT NOT NULL REFERENCES container_image_repositories(id) ON DELETE CASCADE,
    image_id BIGINT REFERENCES container_images(id) ON DELETE SET NULL,
    output_digest VARCHAR(128) NOT NULL,
    platform VARCHAR(64),
    build_started_at TIMESTAMPTZ,
    build_completed_at TIMESTAMPTZ,
    duration_ms BIGINT,
    timing_source VARCHAR(32) NOT NULL CHECK (timing_source IN ('BUILDKIT', 'JENKINS_STAGE', 'GITHUB_STEP', 'UNAVAILABLE')),
    result VARCHAR(32) NOT NULL,
    evidence_version VARCHAR(16) NOT NULL DEFAULT '1.0',
    verification_status VARCHAR(32) NOT NULL CHECK (verification_status IN ('VERIFIED', 'REPORTED', 'MISMATCH', 'UNVERIFIED')),
    evidence_fingerprint VARCHAR(128) NOT NULL,
    UNIQUE (attempt_id, output_digest, timing_source)
);

ALTER TABLE container_images
    ADD COLUMN last_registry_verified_at TIMESTAMPTZ,
    ADD COLUMN retention_status VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN'
        CHECK (retention_status IN ('PROTECTED', 'POLICY_CONFIRMED', 'UNKNOWN', 'AT_RISK', 'EXPIRED', 'MISSING')),
    ADD COLUMN retention_policy_reference VARCHAR(255),
    ADD COLUMN retention_verified_at TIMESTAMPTZ,
    ADD COLUMN protected_until TIMESTAMPTZ;
