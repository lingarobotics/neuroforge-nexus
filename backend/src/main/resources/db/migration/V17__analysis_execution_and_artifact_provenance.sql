-- Historical rows have no authenticated evidence. Never infer it from a tag or supplied digest.
ALTER TABLE docker_engine_connections ADD COLUMN approved_destination TEXT;
ALTER TABLE code_analysis_runs ADD COLUMN execution_attempt_id BIGINT UNIQUE REFERENCES cicd_build_attempts(id);
ALTER TABLE cicd_build_attempts ADD COLUMN evidence_context JSONB;
ALTER TABLE cicd_build_attempts ADD COLUMN evidence_until TIMESTAMP;
ALTER TABLE cicd_build_attempts ADD COLUMN sonar_evidence_closed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE cicd_build_attempts ADD COLUMN oci_evidence_closed BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX idx_attempt_evidence_pending ON cicd_build_attempts(evidence_until) WHERE evidence_until IS NOT NULL;

-- Scope task identity to the authenticated server. Legacy rows remain unclaimed.
ALTER TABLE sonarqube_analyses ADD COLUMN evidence_server_id BIGINT REFERENCES cicd_provider_connections(id);
CREATE UNIQUE INDEX uq_authenticated_ce_task ON sonarqube_analyses(evidence_server_id, ce_task_id)
    WHERE evidence_server_id IS NOT NULL;
CREATE UNIQUE INDEX uq_authenticated_attempt ON sonarqube_analyses(build_attempt_id)
    WHERE evidence_server_id IS NOT NULL AND build_attempt_id IS NOT NULL;
CREATE UNIQUE INDEX uq_authenticated_run ON sonarqube_analyses(code_analysis_run_id)
    WHERE evidence_server_id IS NOT NULL AND code_analysis_run_id IS NOT NULL;

-- One approved output repository per attempt. Multiple attempts may publish identical bytes.
CREATE TABLE cicd_publications (
    attempt_id BIGINT PRIMARY KEY REFERENCES cicd_build_attempts(id),
    repository_id BIGINT NOT NULL REFERENCES container_image_repositories(id),
    digest VARCHAR(71) NOT NULL CHECK (digest ~ '^sha256:[0-9a-f]{64}$'),
    image_id BIGINT REFERENCES container_images(id),
    state VARCHAR(24) NOT NULL CHECK (state IN ('REPORTED','VERIFIED','FAILED','UNAVAILABLE')),
    reported_at TIMESTAMP NOT NULL DEFAULT now(),
    verified_at TIMESTAMP,
    CHECK (state <> 'VERIFIED' OR (image_id IS NOT NULL AND verified_at IS NOT NULL))
);
CREATE INDEX idx_publication_image ON cicd_publications(image_id);
ALTER TABLE container_images ADD COLUMN manifest_verified_at TIMESTAMP;
