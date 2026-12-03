ALTER TABLE resignation_requests
    ADD COLUMN rejection_reason TEXT NULL,
    ADD COLUMN cooldown_until TIMESTAMP NULL,
    DROP CONSTRAINT IF EXISTS resignation_requests_status_check,
    DROP CONSTRAINT IF EXISTS chk_resignation_review_state,
    ADD CONSTRAINT chk_resignation_request_status
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    ADD CONSTRAINT chk_resignation_review_state CHECK (
        (status = 'PENDING' AND reviewed_by IS NULL AND reviewed_at IS NULL
            AND rejection_reason IS NULL AND cooldown_until IS NULL)
        OR (status = 'APPROVED' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL
            AND rejection_reason IS NULL AND cooldown_until IS NULL)
        OR (status = 'REJECTED' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL
            AND rejection_reason IS NOT NULL AND cooldown_until IS NOT NULL)
    );

ALTER TABLE email_delivery_logs
    ALTER COLUMN recipient_user_id DROP NOT NULL,
    ADD COLUMN metadata JSONB NULL,
    DROP CONSTRAINT IF EXISTS chk_email_delivery_type,
    ADD CONSTRAINT chk_email_delivery_type CHECK (
        email_type IN (
            'CREDENTIAL_DELIVERY',
            'CREDENTIAL_REISSUE',
            'PASSWORD_RESET',
            'EMPLOYMENT_NOTICE_NOTIFICATION',
            'EMPLOYMENT_TERMINATION_NOTIFICATION',
            'ROLE_CHANGE_NOTIFICATION',
            'ADMIN_TRANSFER_INVITATION',
            'ADMIN_ACCESS_TRANSFERRED'
        )
    );

CREATE TABLE admin_transfer_requests (
    id BIGSERIAL PRIMARY KEY,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    recipient_email VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'COMPLETED', 'EXPIRED')),
    initiated_by BIGINT NOT NULL REFERENCES users(id),
    recipient_user_id BIGINT NULL REFERENCES users(id),
    expires_at TIMESTAMP NOT NULL,
    completed_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT chk_admin_transfer_completion CHECK (
        (status = 'COMPLETED' AND recipient_user_id IS NOT NULL AND completed_at IS NOT NULL)
        OR (status <> 'COMPLETED' AND recipient_user_id IS NULL AND completed_at IS NULL)
    )
);

CREATE UNIQUE INDEX uq_admin_transfer_one_pending
    ON admin_transfer_requests(status)
    WHERE status = 'PENDING';

CREATE INDEX idx_admin_transfer_expiration
    ON admin_transfer_requests(expires_at)
    WHERE status = 'PENDING';

INSERT INTO audit_logs (actor_id, action, target_type, target_id, correlation_id, metadata)
SELECT NULL,
       'LEGACY_ADMIN_ACCESS_REMOVED',
       'USER',
       user_id,
       'migration-v5-admin-status:' || id,
       jsonb_build_object(
           'previousRole', role,
           'newRole', 'DEVELOPER',
           'employmentStatus', employment_status)
FROM users
WHERE role = 'ADMIN' AND employment_status <> 'ACTIVE';

UPDATE users
SET role = 'DEVELOPER'
WHERE role = 'ADMIN' AND employment_status <> 'ACTIVE';

ALTER TABLE users
    ADD CONSTRAINT chk_admin_employment_active
        CHECK (role <> 'ADMIN' OR employment_status = 'ACTIVE');
