-- ============================================================================
-- NeuroForge Nexus - Milestone 2 Schema (V8): Sprint & Task Management + Kafka Outbox
-- ============================================================================

CREATE TABLE sprints (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    name VARCHAR(200) NOT NULL,
    goal TEXT NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'COMPLETED')),
    created_by BIGINT NOT NULL REFERENCES users(id),
    completed_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT chk_sprints_dates CHECK (end_date > start_date)
);

CREATE INDEX idx_sprints_project_id ON sprints(project_id);
CREATE INDEX idx_sprints_status ON sprints(status);
CREATE INDEX idx_sprints_project_status ON sprints(project_id, status);

CREATE TRIGGER sprints_updated_at
BEFORE UPDATE ON sprints
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE tasks (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    sprint_id BIGINT NOT NULL REFERENCES sprints(id),
    title VARCHAR(200) NOT NULL,
    description TEXT,
    assignee_id BIGINT NULL REFERENCES users(id),
    created_by BIGINT NOT NULL REFERENCES users(id),
    priority VARCHAR(30) NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    status VARCHAR(30) NOT NULL DEFAULT 'TODO' CHECK (status IN ('TODO', 'IN_PROGRESS', 'DONE')),
    story_points INTEGER NOT NULL CHECK (story_points >= 1 AND story_points <= 100),
    completed_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_tasks_project_id ON tasks(project_id);
CREATE INDEX idx_tasks_sprint_id ON tasks(sprint_id);
CREATE INDEX idx_tasks_assignee_id ON tasks(assignee_id);
CREATE INDEX idx_tasks_status ON tasks(status);
CREATE INDEX idx_tasks_sprint_status ON tasks(sprint_id, status);

CREATE TRIGGER tasks_updated_at
BEFORE UPDATE ON tasks
FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TABLE task_status_history (
    id BIGSERIAL PRIMARY KEY,
    task_id BIGINT NOT NULL REFERENCES tasks(id),
    sprint_id BIGINT NOT NULL REFERENCES sprints(id),
    previous_status VARCHAR(30) NULL CHECK (previous_status IS NULL OR previous_status IN ('TODO', 'IN_PROGRESS', 'DONE')),
    new_status VARCHAR(30) NOT NULL CHECK (new_status IN ('TODO', 'IN_PROGRESS', 'DONE')),
    story_points INTEGER NOT NULL,
    changed_by BIGINT NOT NULL REFERENCES users(id),
    changed_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_task_status_history_sprint_changed_at ON task_status_history(sprint_id, changed_at);
CREATE INDEX idx_task_status_history_task_id ON task_status_history(task_id);

CREATE TABLE kafka_outbox_events (
    id BIGSERIAL PRIMARY KEY,
    event_id VARCHAR(64) NOT NULL UNIQUE,
    event_type VARCHAR(64) NOT NULL CHECK (event_type IN ('TaskCreated', 'TaskUpdated', 'TaskCompleted')),
    topic VARCHAR(128) NOT NULL,
    event_key VARCHAR(64) NOT NULL,
    task_id BIGINT NOT NULL REFERENCES tasks(id),
    project_id BIGINT NOT NULL REFERENCES projects(id),
    sprint_id BIGINT NOT NULL REFERENCES sprints(id),
    task_status VARCHAR(30) NOT NULL CHECK (task_status IN ('TODO', 'IN_PROGRESS', 'DONE')),
    payload JSONB NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PROCESSING', 'PUBLISHED', 'FAILED')),
    attempts INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 5,
    next_attempt_at TIMESTAMP NOT NULL DEFAULT now(),
    locked_by VARCHAR(128),
    locked_at TIMESTAMP NULL,
    last_attempt_at TIMESTAMP NULL,
    published_at TIMESTAMP NULL,
    last_error TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_kafka_outbox_pending ON kafka_outbox_events(next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX idx_kafka_outbox_task_id ON kafka_outbox_events(task_id);

CREATE TRIGGER kafka_outbox_events_updated_at
BEFORE UPDATE ON kafka_outbox_events
FOR EACH ROW EXECUTE FUNCTION update_updated_at();
