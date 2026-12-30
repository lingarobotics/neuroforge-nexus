ALTER TABLE ci_builds ADD COLUMN correlation_id UUID;
UPDATE ci_builds SET correlation_id = id WHERE correlation_id IS NULL;
ALTER TABLE ci_builds ALTER COLUMN correlation_id SET NOT NULL;
CREATE UNIQUE INDEX uq_ci_builds_correlation_id ON ci_builds(correlation_id);

ALTER TABLE ci_production_approvals
    ADD COLUMN reservation_state VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE'
        CHECK (reservation_state IN ('AVAILABLE', 'RESERVED', 'DISPATCHED', 'FAILED', 'REQUIRES_RECONCILIATION')),
    ADD COLUMN dispatch_attempts INT NOT NULL DEFAULT 0,
    ADD COLUMN last_dispatch_error VARCHAR(1000),
    ADD COLUMN idempotency_key VARCHAR(200);

CREATE UNIQUE INDEX uq_ci_production_approval_idempotency
    ON ci_production_approvals(idempotency_key) WHERE idempotency_key IS NOT NULL;
