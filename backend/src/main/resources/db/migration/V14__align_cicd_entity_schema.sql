-- Align Milestone 3 tables with their JPA entity mappings.
ALTER TABLE project_repositories
    ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN archived_at TIMESTAMPTZ;

ALTER TABLE ci_deployments
    ADD COLUMN deployment_build_id UUID,
    ADD COLUMN deployment_execution_url VARCHAR(500);

ALTER TABLE ci_rollback_history
    ADD COLUMN pull_request_number INTEGER,
    ADD COLUMN lifecycle_state VARCHAR(40) NOT NULL DEFAULT 'REQUESTED',
    ADD COLUMN merged_at TIMESTAMPTZ,
    ADD COLUMN deployment_id UUID;

ALTER TABLE ci_webhook_events
    ADD COLUMN reconciliation_status VARCHAR(32) NOT NULL DEFAULT 'PENDING';

ALTER TABLE ci_production_approvals
    ADD COLUMN image_digest VARCHAR(128),
    ADD COLUMN deployment_id UUID,
    ADD COLUMN consumed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN consumed_at TIMESTAMPTZ,
    ADD COLUMN consumed_by_deployment_id UUID,
    ADD COLUMN expires_at TIMESTAMPTZ,
    ADD COLUMN revoked BOOLEAN NOT NULL DEFAULT FALSE;
