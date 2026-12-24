-- A dispatch acknowledgement is not necessarily a provider execution ID.
-- Preserve the build row while asynchronous provider correlation is pending.
ALTER TABLE ci_builds
    ALTER COLUMN provider_execution_id DROP NOT NULL;
