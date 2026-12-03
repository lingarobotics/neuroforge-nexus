ALTER TABLE users
    DROP CONSTRAINT IF EXISTS users_employment_status_check;

UPDATE users
SET employment_status = 'TERMINATED'
WHERE employment_status = 'NOT_EMPLOYED';

ALTER TABLE users
    ADD CONSTRAINT chk_users_employment_status
        CHECK (employment_status IN ('ACTIVE', 'IN_NOTICE_PERIOD', 'TERMINATED'));

ALTER TABLE users
    ADD COLUMN notice_start_date DATE;

UPDATE users
SET notice_start_date = notice_period_started_at::date
WHERE employment_status = 'IN_NOTICE_PERIOD'
  AND notice_period_started_at IS NOT NULL;

CREATE INDEX idx_users_due_notice_termination
    ON users (expected_last_working_date, id)
    WHERE employment_status = 'IN_NOTICE_PERIOD';
