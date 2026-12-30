-- D1: Additive transport, capability, and monitoring metadata on docker_engine_connections.
-- Existing rows default to monitoring_enabled = FALSE and REMOTE_ENGINE / OTHER.
ALTER TABLE docker_engine_connections
    ADD COLUMN environment_class VARCHAR(32) NOT NULL DEFAULT 'OTHER'
        CHECK (environment_class IN ('LOCAL', 'DEVELOPMENT', 'TEST', 'STAGING', 'PRODUCTION', 'OTHER')),
    ADD COLUMN endpoint_kind VARCHAR(32) NOT NULL DEFAULT 'REMOTE_ENGINE'
        CHECK (endpoint_kind IN ('WINDOWS_PIPE_GATEWAY', 'LINUX_SOCKET_GATEWAY', 'REMOTE_ENGINE', 'REMOTE_GATEWAY')),
    ADD COLUMN daemon_id VARCHAR(128),
    ADD COLUMN api_version VARCHAR(32),
    ADD COLUMN minimum_api_version VARCHAR(32),
    ADD COLUMN negotiated_api_version VARCHAR(32),
    ADD COLUMN operating_system VARCHAR(100),
    ADD COLUMN architecture VARCHAR(64),
    ADD COLUMN monitoring_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN monitoring_status VARCHAR(32) NOT NULL DEFAULT 'DISABLED'
        CHECK (monitoring_status IN ('DISABLED', 'IDLE', 'ACTIVE', 'BACKOFF', 'INCOMPATIBLE', 'REAPPROVAL_REQUIRED')),
    ADD COLUMN last_successful_health_at TIMESTAMPTZ,
    ADD COLUMN last_successful_inventory_at TIMESTAMPTZ,
    ADD COLUMN credential_version BIGINT NOT NULL DEFAULT 1,
    ADD COLUMN certificate_expires_at TIMESTAMPTZ,
    ADD COLUMN registration_generation BIGINT NOT NULL DEFAULT 1,
    ADD COLUMN capabilities_json JSONB;
