# NeuroForge Nexus M3 Audit and Finalization Report

**Audit date:** 30 December 2026  
**Branch:** `feature/milestone-three-implementation`  
**HEAD at inspection:** `96c550323fccbfd1431adb3492b38757cac113c5`

## Executive summary

Docker Engine integration, the Windows Docker Gateway, Docker observability and OCI registry integration are part of Milestone 3.

The implementation was reviewed across the backend, frontend, gateway, database migrations and documentation. The audit identified and corrected several issues involving response data exposure, inventory reconciliation, collection scheduling, Docker API negotiation, lifecycle event handling, image metadata and dashboard counts.

A separate investigation addressed a Docker inventory persistence failure caused by lifecycle event data exceeding the original database column limits. The correction introduces a wider action column and bounded SHA-256 event fingerprints.

The reported automated validation completed successfully across the targeted backend suite, full backend verification, Docker Gateway tests and Angular production build.

## Repository baseline

The repository was inspected on `feature/milestone-three-implementation`.

**HEAD:** `96c550323fccbfd1431adb3492b38757cac113c5`

The working tree contained the implementation changes under review. The previous repository inspection recorded a synchronized upstream and no staged changes.

Generated .NET build output was excluded from source control through scoped `.gitignore` rules.

This report records the implementation and validation findings associated with the stated inspection baseline.

## Implementation review

### 1. Credential and secret exposure

`DockerInfrastructureController` previously returned collection runs and inventory entities directly.

The implementation now maps collection runs, containers, local images, Engine metrics, container metrics and lifecycle events to explicit response DTOs.

Nested Engine and credential-bearing fields are excluded from these response contracts.

The registration DTOs already redacted certificates from `toString()` and remain unchanged.

### 2. Inventory completeness

Container collection is capped at 2,000.

The implementation treats reaching this limit as an incomplete container inventory and skips destructive removal reconciliation. Complete scans can still mark genuinely absent containers as removed.

Partial collections:

- Record a partial collection status.
- Retain the previous inventory.
- Avoid advancing the last complete inventory timestamp.
- Mark collection metrics incomplete when statistics or events are incomplete.

This prevents incomplete observations from being interpreted as authoritative inventory state.

### 3. Scheduler and collection overlap

`DockerInventoryService` enforces an in-memory in-flight guard shared by manual and scheduled collection.

The scheduler also handles executor queue rejection by removing the corresponding scheduler state and logging an eligibility warning. This prevents a rejected task from permanently suppressing future collection.

The database lease entity remains a persistence model rather than distributed collection coordination. The documented topology is single-instance or externally coordinated.

### 4. Docker API negotiation

The previous fixed compatibility guard requiring the daemon minimum API version to be below 1.44 was removed.

The client now validates the daemon's reported API range and calculates the negotiated intersection using its tested API set of 1.43 through 1.47.

A daemon supporting API versions 1.44 through 1.57 can therefore negotiate version 1.47.

Unsupported ranges, including ranges whose minimum is above 1.47, are rejected.

### 5. Lifecycle event confidentiality

Docker lifecycle actions are normalized into allowlisted operational categories before persistence.

Supported categories include:

- `start`
- `stop`
- `create`
- `die`
- `exec`
- `pull`
- `push`
- `update`

Unknown and command-bearing actions are normalized to `other`.

Raw command arguments are not persisted or returned through this path.

### 6. Image metadata

The collection path attempts bounded Docker image inspection and persists architecture, operating system, parent image and configuration identity where Docker supplies the information.

The Docker image ID remains the configuration identity used by the existing implementation.

Manifest document size is not substituted for Docker image content size in the corrected image-observation path.

### 7. Dashboard counts

The Docker overview now counts active containers and images instead of all historical observation rows.

Removed observations are excluded from active totals.

### 8. Docker collection persistence correction

The Docker collection failure was investigated on 29 December.

Selecting **Collect now** returned a successful API envelope, but the nested INVENTORY run failed. The Engine remained HEALTHY, while the run recorded no incarnation ID, zero requested, observed and failed counts, and no updated last successful inventory timestamp.

The backend reported SQLState `22001`, with the error:

`value too long for type character varying(128)`

The investigation traced the issue to lifecycle event persistence.

The V19 implementation constructed event fingerprints by concatenating epoch milliseconds, event type, Actor ID and action with colons. A bounded diagnostic sample of 256 events contained 170 reconstructed keys exceeding the 128-character database limit. The action field could also exceed its original 64-character limit.

The production exception did not identify the exact event that triggered the failure, but the schema and fingerprint construction reproduced the underlying length problem.

**The correction includes:**

- V20 migration widening the non-null lifecycle action column to PostgreSQL `TEXT`.
- Matching persistence entity changes.
- New 64-character lowercase SHA-256 fingerprints generated from a UTF-8 JSON array containing the four event identity fields.
- Legacy fingerprint replay checks for events whose previous fingerprint fits within the existing column.
- Preservation of the existing event time precision and incarnation/fingerprint uniqueness constraint.
- Failure logging containing Engine, run and correlation IDs, exception class and validated SQLState, without exposing SQL, parameters, event payloads or exception text.

No historical fingerprint backfill is required. Existing event records remain intact.

The application also retains the distinction between the collection API envelope and the nested collection-run result. A successful API response does not by itself indicate that inventory persistence succeeded.

The detailed investigation, collection/write sequence, root cause, migration changes and test evidence are documented in `DOCKER_COLLECTION_FAILURE.md`.

### 9. Documentation placement

The Docker and OCI documents were moved from `docs/milestones/milestone-four/` into `docs/milestones/milestone-three/`.

The documents are:

- `DOCKER_COLLECTION_FAILURE.md`
- `DOCKER_ENGINE_VERIFICATION.md`
- `DOCKER_OBSERVABILITY_ARCHITECTURE.md`
- `OCI_REGISTRY.md`

The observability architecture title and availability/readiness terminology were also corrected to reflect M3 ownership.

## Environment verification

### Docker Engine and Windows Gateway

The local Windows Docker Desktop environment was used to verify Engine connectivity and inventory access.

The environment included:

- Docker Desktop Engine 29.10.1.
- Local gateway endpoint `https://127.0.0.1:23760`.
- Gateway forwarding through the Docker Desktop named pipe.
- HTTPS with mutual TLS.
- Server certificate validation and client certificate authentication.
- Docker daemon API 1.57.
- NeuroForge API negotiation at version 1.47.

The versioned Docker events endpoint returned HTTP 200.

The gateway's initial allowed-client thumbprint was incorrect. The configured thumbprint was corrected and the gateway was freshly restarted.

After the correction, Engine registration through the NeuroForge UI succeeded. The connection reached ACTIVE and health reported HEALTHY.

Read-only inventory inspection returned:

- 10 containers.
- 14 images.

Docker Engine health and inventory collection also succeeded after the gateway correction, and the local containers and images appeared in NeuroForge.

The separate lifecycle persistence investigation subsequently identified the V19 schema issue described earlier. Connectivity and collection success are distinct from the database persistence correction.

The gateway configuration, certificate setup, registration and connectivity investigation are documented in `DOCKER_ENGINE_VERIFICATION.md`.

### OCI registry integration

The local Docker Distribution registry was registered and inspected through NeuroForge.

| Property | Verified value |
|---|---|
| Endpoint | `http://localhost:5000` |
| Container | `nexus-local-registry` |
| Volume | `nexus-registry-data` |
| Registry type | `OCI_GENERIC` |
| Connection status | ACTIVE |
| Health | HEALTHY |
| Repository discovery | 1 repository |
| Tag discovery | 1 tag |
| Manifest discovery | 3 manifests |

The `/v2/` endpoint returned HTTP 200.

Anonymous loopback access was explicitly approved for this local registry configuration.

Tag discovery completed successfully with four observations.

The repository `neuroforge-jenkins-agent` was associated with its source repository through the application UI. The resulting association was verified as ACTIVE.

### Jenkins agent image provenance

The Jenkins agent image was manually built and pushed to the local registry.

The recorded image evidence includes:

| Artifact | Digest |
|---|---|
| Image index | `sha256:cb2a33c13295cb6da364e6e50904d56fe24029b1171f6c2826dcfae1cd2cab52` |
| Platform manifest | `sha256:0b69c93dfba0ad26c45aa8580855f64f9a1a79c2eb09e069e332b9af58715ba8` |
| Config | `sha256:9784d6fb98c1a93facad9306b2b1201789c646d7a96c7305317ec4feeb284d4f` |
| Attestation manifest | `sha256:cda05a724ddabc033edff66779e85c89e7c36dcc99190298cc61059d07ed8e92` |
| Provenance document | `sha256:cb562951adb35af4a59b58c4c0172d92d37206fa750efed1ffdf0a64b415c353` |

BuildKit SLSA provenance v1 records:

- Source repository: `https://github.com/lingarobotics/neuroforge-nexus.git`
- Revision: `96c550323fccbfd1431adb3492b38757cac113c5`
- Context: `.`
- Dockerfile: `jenkins-agent`
- Platform: `linux/amd64`
- Base image: `jenkins/inbound-agent:jdk25`

Five digest checks passed and provenance digest integrity was verified. This records digest integrity, not cryptographic signature verification.

The image was manually published. It is Jenkins infrastructure and must not be confused with an automated NeuroForge application CI publication.

## Automated validation

### Backend targeted suite

Command:

`mvn -f backend/pom.xml test "-Dtest=DockerEngineApprovalTest,DockerEngineMtlsTest,DockerEngineReaderFactoryTest,DockerInventoryServiceTest,DockerObservabilityTest,RegistryInventoryTest,RegistryTransportTest,ExecutionEvidenceTest" "-Dm3.postgres=false"`

Results:

- 42 tests run.
- 42 passed.
- 0 failures.
- 0 errors.
- 0 skipped.

### Full backend verification

Command:

`mvn -f backend/pom.xml verify "-Dm3.postgres=false"`

Results:

- 196 tests run.
- 193 passed.
- 0 failures.
- 0 errors.
- 3 PostgreSQL-related tests skipped because `-Dm3.postgres=false`.
- Maven verification succeeded.

### Docker Gateway

Command:

`dotnet test gateway/NeuroForge.DockerGateway.Tests/NeuroForge.DockerGateway.Tests.csproj`

Results:

- 19 passed.
- 0 failed.
- 0 skipped.

### Angular frontend

Command:

`Set-Location frontend; npm.cmd run build`

Result:

- Angular production build succeeded.
- Application bundles were generated successfully.

### Persistence correction tests

The lifecycle event persistence correction was tested separately.

- The initial Docker API mock fixture was corrected to advertise a compatible minimum API version.
- Both tests in `DockerInventoryServiceTest` passed after the fixture correction.
- H2 in PostgreSQL compatibility mode reproduced the failed write and rollback at the original V19 action width.
- The V20 SQL was applied in the test.
- Collection then succeeded with a 147-character action.
- A separate write using the 236-character legacy fingerprint reproduced SQLState `22001`.
- Tests covered mixed-format replay, deterministic and distinct fingerprints, allowlisted attributes, persisted run status and Engine samples.
- The Docker client was mocked.

The separate persistence investigation reported 179 tests, with 176 passed, 0 failures, 0 errors and 3 skipped. PostgreSQL Testcontainers tests were disabled for that run.

These results document the application-side correction and its local test coverage.

## Conclusion

The M3 implementation covers Docker Engine connectivity, the Windows Docker Gateway, infrastructure inventory, observability, lifecycle event handling and OCI registry integration.

The audit identified and corrected issues across API response boundaries, inventory reconciliation, scheduler behavior, API negotiation, event confidentiality, image metadata and dashboard aggregation.

The Docker collection persistence investigation also identified the lifecycle event schema limitation and introduced the V20 migration and bounded fingerprint implementation.

The reported validation results demonstrate successful targeted backend testing, full backend verification, gateway testing and Angular production compilation.

Docker Engine connectivity, registration and local inventory collection were demonstrated in the Windows environment. OCI registry discovery and repository association were also demonstrated against the local registry.

The implementation, supporting documentation and recorded test evidence establish the M3 engineering work completed in this audit.