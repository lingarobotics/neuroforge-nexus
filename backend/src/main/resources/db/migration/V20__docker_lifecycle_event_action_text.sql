-- Docker exec actions can include the full command. Keep V19 fingerprints and their unique index.
ALTER TABLE docker_lifecycle_events ALTER COLUMN action TYPE TEXT;
