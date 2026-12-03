ALTER TABLE initial_admin_registration
    ADD COLUMN keycloak_subject VARCHAR(255) NULL,
    ADD COLUMN verification_expires_at TIMESTAMP NULL,
    ADD COLUMN processing_until TIMESTAMP NULL;

CREATE UNIQUE INDEX uq_initial_admin_registration_keycloak_subject
    ON initial_admin_registration (keycloak_subject)
    WHERE keycloak_subject IS NOT NULL;
