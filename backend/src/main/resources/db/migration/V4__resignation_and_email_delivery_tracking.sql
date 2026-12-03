CREATE TABLE resignation_requests (
    id BIGSERIAL PRIMARY KEY,
    employee_id BIGINT NOT NULL REFERENCES users(id),
    reason VARCHAR(1000) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'APPROVED')),
    requested_at TIMESTAMP NOT NULL DEFAULT now(),
    reviewed_by BIGINT REFERENCES users(id),
    reviewed_at TIMESTAMP NULL,
    CONSTRAINT chk_resignation_review_state CHECK (
        (status = 'PENDING' AND reviewed_by IS NULL AND reviewed_at IS NULL)
        OR (status = 'APPROVED' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL)
    )
);

CREATE UNIQUE INDEX uq_resignation_one_pending_per_employee
    ON resignation_requests(employee_id)
    WHERE status = 'PENDING';

CREATE INDEX idx_resignation_requests_status_requested
    ON resignation_requests(status, requested_at);

ALTER TABLE email_delivery_logs
    DROP CONSTRAINT IF EXISTS email_delivery_logs_email_type_check,
    DROP CONSTRAINT IF EXISTS email_delivery_logs_delivery_status_check,
    ADD COLUMN event_key VARCHAR(160) NULL,
    ADD COLUMN provider_message_id VARCHAR(255) NULL,
    ADD COLUMN locked_at TIMESTAMP NULL,
    ADD COLUMN max_attempts INTEGER NOT NULL DEFAULT 5;

UPDATE email_delivery_logs
SET delivery_status = 'ACCEPTED'
WHERE delivery_status = 'SENT';

ALTER TABLE email_delivery_logs
    ADD CONSTRAINT chk_email_delivery_type CHECK (
        email_type IN (
            'CREDENTIAL_DELIVERY',
            'CREDENTIAL_REISSUE',
            'PASSWORD_RESET',
            'EMPLOYMENT_NOTICE_NOTIFICATION',
            'EMPLOYMENT_TERMINATION_NOTIFICATION'
        )
    ),
    ADD CONSTRAINT chk_email_delivery_status CHECK (
        delivery_status IN ('PENDING', 'PROCESSING', 'ACCEPTED', 'DELIVERED', 'BOUNCED', 'FAILED')
    );

CREATE UNIQUE INDEX uq_email_delivery_event_key
    ON email_delivery_logs(event_key)
    WHERE event_key IS NOT NULL;

CREATE INDEX idx_email_delivery_pending_events
    ON email_delivery_logs(delivery_status, created_at)
    WHERE delivery_status = 'PENDING';

CREATE TABLE brevo_webhook_events (
    event_key VARCHAR(64) PRIMARY KEY,
    processed_at TIMESTAMP NOT NULL DEFAULT now()
);

ALTER TABLE account_deactivation_outbox
    DROP CONSTRAINT IF EXISTS account_deactivation_outbox_status_check,
    ADD CONSTRAINT chk_deactivation_outbox_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED'));

ALTER TABLE account_deactivation_outbox
    ADD COLUMN event_key VARCHAR(160) NULL;

UPDATE account_deactivation_outbox
SET event_key = 'employee-termination:' || user_id || ':' || id
WHERE event_key IS NULL;

CREATE UNIQUE INDEX uq_deactivation_outbox_event_key
    ON account_deactivation_outbox(event_key);
