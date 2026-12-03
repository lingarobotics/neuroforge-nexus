-- ============================================================================
-- NeuroForge Nexus - Immutable Role-Independent Application IDs (V7)
-- ============================================================================
-- Administrator application ID is always 'ADMIN'.
-- Non-administrator employees receive sequential 'EMPLOYEE_XXXX' IDs from a
-- single persistent sequence row ('EMPLOYEE') in user_id_sequences.

INSERT INTO user_id_sequences (role, next_val)
VALUES ('EMPLOYEE', 1)
ON CONFLICT (role) DO NOTHING;

-- Temporarily avoid collisions with any existing values while migrating.
UPDATE users
SET user_id = '__MIGRATING_' || id::text
WHERE role <> 'ADMIN'
  AND user_id NOT LIKE 'EMPLOYEE_%';

WITH numbered_employees AS (
    SELECT id,
           ROW_NUMBER() OVER (ORDER BY id ASC) AS seq
    FROM users
    WHERE role <> 'ADMIN'
      AND user_id LIKE '__MIGRATING_%'
),
existing_max AS (
    SELECT COALESCE(
        MAX(CASE
            WHEN user_id ~ '^EMPLOYEE_[0-9]+$'
            THEN SUBSTRING(user_id FROM '^EMPLOYEE_([0-9]+)$')::bigint
            ELSE 0
        END),
        0
    ) AS max_seq
    FROM users
)
UPDATE users u
SET user_id = 'EMPLOYEE_' || LPAD((existing_max.max_seq + numbered_employees.seq)::text, 4, '0')
FROM numbered_employees, existing_max
WHERE u.id = numbered_employees.id;

UPDATE users
SET user_id = 'ADMIN'
WHERE role = 'ADMIN'
  AND user_id <> 'ADMIN';

UPDATE user_id_sequences
SET next_val = GREATEST(
    next_val,
    (
        SELECT COALESCE(
            MAX(CASE
                WHEN user_id ~ '^EMPLOYEE_[0-9]+$'
                THEN SUBSTRING(user_id FROM '^EMPLOYEE_([0-9]+)$')::bigint
                ELSE 0
            END),
            0
        ) + 1
        FROM users
    )
)
WHERE role = 'EMPLOYEE';
