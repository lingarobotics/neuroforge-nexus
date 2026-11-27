-- ============================================================================
-- NeuroForge Nexus - Milestone 1 Schema (V1)
-- ============================================================================
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    user_id VARCHAR(50) NOT NULL UNIQUE,
    keycloak_subject VARCHAR(255) NOT NULL UNIQUE,
    name VARCHAR(200) NOT NULL,
    email VARCHAR(255) NOT NULL UNIQUE,
    role VARCHAR(50) NOT NULL CHECK (role IN ('ADMIN','PROJECT_MANAGER','DEVELOPER','TESTER','DEVOPS_ENGINEER')),
    employment_status VARCHAR(50) NOT NULL CHECK (employment_status IN ('ACTIVE','IN_NOTICE_PERIOD','NOT_EMPLOYED')),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE user_id_sequences (
    role VARCHAR(50) PRIMARY KEY,
    next_val BIGINT NOT NULL DEFAULT 1
);

INSERT INTO user_id_sequences (role, next_val) VALUES
    ('ADMIN', 1), ('PROJECT_MANAGER', 1), ('DEVELOPER', 1), ('TESTER', 1), ('DEVOPS_ENGINEER', 1);

CREATE TABLE projects (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description TEXT,
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','ARCHIVED')),
    owner_id BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE project_memberships (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    user_id BIGINT NOT NULL REFERENCES users(id),
    assigned_at TIMESTAMP NOT NULL DEFAULT now(),
    ended_at TIMESTAMP NULL,
    assignment_status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE' CHECK (assignment_status IN ('ACTIVE','ENDED')),
    CONSTRAINT chk_membership_status_dates CHECK (
        (assignment_status = 'ACTIVE' AND ended_at IS NULL)
        OR (assignment_status = 'ENDED' AND ended_at IS NOT NULL)
    )
);

CREATE UNIQUE INDEX uq_active_project_membership
ON project_memberships (project_id, user_id) WHERE ended_at IS NULL;

CREATE TABLE initial_admin_registration (
    id BIGINT PRIMARY KEY CHECK (id = 1),
    authorized_email VARCHAR(255),
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','INITIATED','VERIFIED','COMPLETED','FAILED')),
    completed_at TIMESTAMP NULL,
    correlation_id VARCHAR(255),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

INSERT INTO initial_admin_registration (id, status) VALUES (1, 'PENDING');

CREATE TABLE audit_logs (
    id BIGSERIAL PRIMARY KEY,
    actor_id BIGINT REFERENCES users(id),
    action VARCHAR(100) NOT NULL,
    target_type VARCHAR(100) NOT NULL,
    target_id VARCHAR(255),
    timestamp TIMESTAMP NOT NULL DEFAULT now(),
    correlation_id VARCHAR(255),
    metadata JSONB
);

CREATE TABLE account_deactivation_outbox (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    keycloak_subject VARCHAR(255) NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','COMPLETED','FAILED')),
    attempts INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 5,
    next_attempt_at TIMESTAMP NOT NULL DEFAULT now(),
    locked_by VARCHAR(255),
    locked_at TIMESTAMP NULL,
    last_attempt_at TIMESTAMP NULL,
    last_error TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_users_role ON users(role);
CREATE INDEX idx_users_employment_status ON users(employment_status);
CREATE INDEX idx_projects_owner ON projects(owner_id);
CREATE INDEX idx_project_memberships_user ON project_memberships(user_id);
CREATE INDEX idx_project_memberships_project ON project_memberships(project_id);
CREATE INDEX idx_audit_logs_actor ON audit_logs(actor_id);
CREATE INDEX idx_audit_logs_timestamp ON audit_logs(timestamp);
CREATE INDEX idx_deactivation_outbox_pending
ON account_deactivation_outbox (next_attempt_at)
WHERE status = 'PENDING';
CREATE INDEX idx_deactivation_outbox_failed_retry ON account_deactivation_outbox(updated_at) WHERE status = 'FAILED';

CREATE OR REPLACE FUNCTION update_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER users_updated_at
BEFORE UPDATE ON users
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TRIGGER projects_updated_at
BEFORE UPDATE ON projects
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TRIGGER initial_admin_registration_updated_at
BEFORE UPDATE ON initial_admin_registration
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TRIGGER account_deactivation_outbox_updated_at
BEFORE UPDATE ON account_deactivation_outbox
FOR EACH ROW EXECUTE FUNCTION update_updated_at();