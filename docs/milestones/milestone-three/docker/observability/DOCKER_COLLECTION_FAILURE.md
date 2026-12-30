# Docker Collection Failure and Persistence Debugging

This incident guide records the persistence failure and its verification boundary. See [Docker architecture](../architecture/DOCKER_OBSERVABILITY_ARCHITECTURE.md), [Engine connectivity verification](../engine/DOCKER_ENGINE_VERIFICATION.md), the [M3 backend and database guide](../../M3_BACKEND_AND_DATABASE.md), and the [schema reference](../../M3_SCHEMA_REFERENCE.md).

The collection and rollback path is implemented in [DockerInventoryService](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerInventoryService.java), with persistence regression coverage in [DockerInventoryServiceTest](../../../../../backend/src/test/java/com/neuroforge/nexus/cicd/integration/docker/DockerInventoryServiceTest.java). The action-column change is [V20](../../../../../backend/src/main/resources/db/migration/V20__docker_lifecycle_event_action_text.sql).

## 29 December 2026 | Incident

After [registration and inventory inspection](../engine/DOCKER_ENGINE_VERIFICATION.md), selecting **Collect now** returned a successful API envelope, but the nested INVENTORY run failed.

The Docker Engine connection remained HEALTHY. The collection run lasted approximately 1,874 ms. Its incarnation ID was null, and the requested, observed and failed item counts were all zero. The last successful inventory timestamp remained null.

The backend reported SQLState `22001` with the message `value too long for type character varying(128)`. The exception was classified as `DataIntegrityViolationException`.

## Collection and persistence flow

The collection follows this sequence:

1. `DockerInventoryService.collectInventoryAndStats` validates the active, approved connection and commits a RUNNING collection record in a separate transaction.
2. The Docker reader obtains the Engine version and information, containers, images, a 60-second event window and one-shot statistics for running containers. These reads happen outside the inventory write transaction.
3. The write transaction checks the connection status and configuration generation, resolves the Engine incarnation and updates connection metadata. It then upserts containers and images, reconciles missing entries, writes container metric samples and lifecycle events, persists the Engine sample and marks the run SUCCEEDED.
4. If an event insert fails, the transaction rolls back the earlier inventory writes and the successful inventory timestamp. A separate transaction records the run as FAILED.

The zero counters in the failed run do not indicate that Docker returned no objects. The failure occurred during persistence, before the transaction could commit its results.

## Investigation

The operator's mTLS diagnostic successfully received HTTP 200 from `/v1.47/events`.

A bounded sample of 256 events was inspected. Of these, 170 reconstructed event keys exceeded the database column limit of 128 characters.

| Field | Sample maximum | V19 column limit |
|---|---:|---:|
| Type | 9 | 32 |
| Actor ID | 64 | 128 |
| Action | 147 | 64 |
| Concatenated fingerprint | 236 | 128 |

The daemon ID measured 36 characters. Container and image IDs reached 64 and 71 characters respectively, both within their column limits.

The inventory path does not populate image parent or config digests. Engine metric samples contain no string columns.

V19 constructed the lifecycle fingerprint by joining epoch milliseconds, event type, Actor ID and action with colons. The resulting value could exceed the `VARCHAR(128)` limit. The action itself could also exceed its `VARCHAR(64)` limit.

The production exception did not identify the exact failing row. The diagnostic sample confirmed the length problem, but it did not establish which event caused the incident or the maximum length of future event windows.

## Database and application changes

### Action column

`V20__docker_lifecycle_event_action_text.sql` widens the non-null action column to PostgreSQL `TEXT`.

The entity mapping was updated to match. Existing rows are preserved. The fingerprint column remains `VARCHAR(128)`, and the existing unique constraint on incarnation and fingerprint remains unchanged.

### Event fingerprint

New fingerprints are generated as 64-character lowercase hexadecimal SHA-256 values.

The hash input is a UTF-8 JSON array containing the same four identity fields in their existing order. JSON encoding keeps delimiters, null values and strings unambiguous.

Event time precision has not changed. The reader continues to derive the event timestamp from Docker seconds and stores `timeNano` separately.

When a new-format fingerprint is not found for an incarnation, the collector checks the legacy fingerprint if it can fit within the existing column limit. It compares the stored event fields before treating the event as a replay. No historical fingerprint backfill is required.

The UI does not depend on readable fingerprints. API consumers should treat fingerprint values as opaque identifiers.

### Failure logging

Collection failure logging now records the Engine ID, run ID, correlation ID, exception class and validated SQLState.

SQL statements, parameters, event payloads and exception messages are excluded from these logs. The API failure response continues to expose only the exception class.

## Compatibility considerations

The widened action column should remain in place if application code is reverted. Narrowing it again may fail when rows contain longer action values.

Older collectors cannot recognize the new fingerprint format and may still encounter the original length failure. Avoid running old and new collector versions together.

## Verification

The initial `DockerInventoryServiceTest` mock advertised an incompatible minimum Docker API version. After correcting the fixture, both tests passed.

H2 running in PostgreSQL compatibility mode reproduced the failed write and transaction rollback with the original V19 action-column width. After executing the V20 SQL, collection completed successfully with a 147-character action.

A separate insert using the 236-character legacy fingerprint reproduced SQLState `22001`.

Additional tests covered:

- Legacy and new-format event replay.
- Deterministic fingerprint generation.
- Distinct fingerprints for distinct event identities.
- Allowlisted event attributes.
- Persisted collection run status.
- Engine metric sample persistence.

The Docker client was mocked during these tests.

The full backend verification completed successfully:

`mvn -f backend/pom.xml verify`

| Result | Count |
|---|---:|
| Tests reported | 179 |
| Passed | 176 |
| Failed | 0 |
| Errors | 0 |
| Skipped | 3 |

PostgreSQL Testcontainers tests were disabled to avoid creating containers. These results establish the local test behavior, not a live PostgreSQL migration.

## Live verification

Live migration and collection verification remain outstanding.

After restarting the backend, verify that Flyway applies V20 successfully in the intended database schema.

Then:

1. Open the registered Docker Engine and select **Collect now**.
2. Confirm that the nested INVENTORY run reaches SUCCEEDED.
3. Confirm that the Engine incarnation ID is populated.
4. Confirm that the last successful inventory timestamp advances.
5. Compare the observed count with the current container and image inventory.
6. Repeat collection within the overlapping event window and confirm that identical events are stored only once per incarnation.
7. When a long Docker action is available, confirm that it persists and can be read back.

Do not share raw API response bodies or diagnostic payloads containing infrastructure details.

## Security

The Docker infrastructure API uses explicit response DTOs for collection runs, containers, images, metrics and lifecycle events. It does not directly expose credential-bearing Engine persistence entities.

Lifecycle actions are normalized to allowlisted operational categories before persistence. Command arguments and other raw action payload details are not stored or returned through this path.