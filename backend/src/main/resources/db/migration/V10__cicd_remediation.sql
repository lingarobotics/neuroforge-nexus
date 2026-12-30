-- Milestone 3 Remediation: Production approvals and extended rollback tracking
-- Additive migration only. Preserves V1-V9.

CREATE TABLE ci_production_approvals (
    id UUID PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    repository_id UUID NOT NULL REFERENCES project_repositories(id) ON DELETE CASCADE,
    build_id UUID NOT NULL REFERENCES ci_builds(id) ON DELETE CASCADE,
    image_id UUID REFERENCES ci_container_images(id) ON DELETE SET NULL,
    environment_name VARCHAR(32) NOT NULL DEFAULT 'PRODUCTION' CHECK (environment_name IN ('PRODUCTION')),
    decision VARCHAR(32) NOT NULL CHECK (decision IN ('APPROVED', 'REJECTED')),
    reason VARCHAR(500),
    approved_by_user_id BIGINT NOT NULL REFERENCES users(id),
    approved_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_ci_prod_approvals_project ON ci_production_approvals(project_id);
CREATE INDEX idx_ci_prod_approvals_build ON ci_production_approvals(build_id);

ALTER TABLE ci_rollback_history
    ADD COLUMN IF NOT EXISTS branch_name VARCHAR(150),
    ADD COLUMN IF NOT EXISTS pull_request_url VARCHAR(500);
