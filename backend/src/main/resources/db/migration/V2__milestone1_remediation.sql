-- ============================================================================
-- NeuroForge Nexus - Milestone 1 Remediation Schema (V2)
-- ============================================================================

ALTER TABLE users
    ADD COLUMN notice_period_started_at TIMESTAMP NULL,
    ADD COLUMN expected_last_working_date DATE NULL,
    ADD COLUMN notice_period_reason TEXT NULL,
    ADD COLUMN terminated_at TIMESTAMP NULL,
    ADD COLUMN termination_effective_date DATE NULL,
    ADD COLUMN termination_reason TEXT NULL,
    ADD COLUMN credential_status VARCHAR(50) NOT NULL DEFAULT 'PENDING_APPROVAL';

ALTER TABLE users
    ADD CONSTRAINT chk_users_credential_status
        CHECK (credential_status IN ('PENDING_APPROVAL', 'DELIVERED', 'FAILED', 'ACTIVE'));

UPDATE users
SET credential_status = 'ACTIVE'
WHERE role = 'ADMIN' AND employment_status = 'ACTIVE';

CREATE TABLE email_delivery_logs (
    id BIGSERIAL PRIMARY KEY,
    recipient_user_id BIGINT NOT NULL REFERENCES users(id),
    recipient_email VARCHAR(255) NOT NULL,
    email_type VARCHAR(50) NOT NULL CHECK (email_type IN ('CREDENTIAL_DELIVERY', 'CREDENTIAL_REISSUE', 'PASSWORD_RESET')),
    delivery_status VARCHAR(50) NOT NULL CHECK (delivery_status IN ('PENDING', 'SENT', 'FAILED')),
    attempts INTEGER NOT NULL DEFAULT 0,
    last_attempt_at TIMESTAMP NULL,
    sent_at TIMESTAMP NULL,
    failure_reason TEXT NULL,
    initiated_by BIGINT REFERENCES users(id),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_email_delivery_recipient ON email_delivery_logs(recipient_user_id);
CREATE INDEX idx_email_delivery_status ON email_delivery_logs(delivery_status);

CREATE TRIGGER email_delivery_logs_updated_at
BEFORE UPDATE ON email_delivery_logs
FOR EACH ROW EXECUTE FUNCTION update_updated_at();
