# NeuroForge Nexus M3 Audit and Finalization Report

**Audit date:** 30 December 2026  
**Branch:** `feature/milestone-three-implementation`  
**HEAD at inspection:** `96c550323fccbfd1431adb3492b38757cac113c5`  
**Scope:** Docker Engine integration, Windows Docker Gateway, Docker observability, OCI registry integration, and associated M3 implementation and documentation.

---

## 1. Executive Summary

Docker Engine integration, the Windows Docker Gateway, Docker observability, and OCI registry integration form part of the NeuroForge Nexus Milestone 3 implementation.

The implementation was reviewed across the backend, frontend, gateway, database migrations, and supporting documentation. The audit identified and corrected issues involving:

- API response boundaries and sensitive data exposure.
- Inventory completeness and destructive reconciliation.
- Scheduled and manual collection overlap.
- Docker daemon API-version negotiation.
- Lifecycle event confidentiality and normalization.
- Docker image metadata collection.
- Dashboard aggregation of active inventory.
- Lifecycle event persistence and database column limits.

A separate investigation on 29 December identified a persistence failure in Docker inventory collection. The failure originated from lifecycle event data exceeding the original database column limits. The correction introduces the V20 migration, a widened lifecycle action column, and bounded SHA-256 event fingerprints.

The reported automated validation completed successfully across the targeted backend suite, full backend verification, Docker Gateway tests, and Angular production build. The persistence correction was additionally tested against the original failure condition and the corrected schema.

Live environment verification established Docker Engine connectivity through the Windows gateway, successful Engine registration, healthy connection status, and read-only inventory collection. The local OCI registry was also registered and inspected, with repository, tag, and manifest discovery demonstrated.

This report records the implementation findings and validation evidence associated with the stated repository inspection baseline.

---

## 2. Repository Baseline

The repository was inspected on:

`feature/milestone-three-implementation`

**HEAD:**

`96c550323fccbfd1431adb3492b38757cac113c5`

The working tree contained the implementation changes under review. The previous repository inspection recorded a synchronized upstream and no staged changes.

Generated .NET build output was excluded from source control through scoped `.gitignore` rules.

This report describes the implementation and validation findings associated with the stated inspection baseline. The HEAD identifies the repository revision used for the inspection; it should not be interpreted as proof that every working-tree change described here was already committed.

---

## 3. Implementation Review

### 3.1 Credential and Secret Exposure

`DockerInfrastructureController` previously returned collection runs and inventory entities directly.

The response path now maps the following data to explicit response DTOs:

- Collection runs.
- Containers.
- Local images.
- Engine metrics.
- Container metrics.
- Lifecycle events.

The response contracts exclude nested Engine and credential-bearing fields that should not be exposed through the infrastructure API.

The registration DTOs already redact certificate material from their `toString()` representations and were left unchanged.

**Outcome:** Docker infrastructure responses use explicit API contracts rather than exposing persistence entities directly. Sensitive nested fields are excluded from these response contracts.

### 3.2 Inventory Completeness and Reconciliation

Container collection is capped at 2,000 records.

Reaching this limit is treated as an incomplete container inventory. Destructive removal reconciliation is skipped because the collected result cannot establish that unobserved containers are genuinely absent.

Collection behavior now distinguishes complete and partial observations.

Partial collections:

- Record a partial collection status.
- Retain the previous inventory.
- Avoid advancing the last complete inventory timestamp.
- Mark collection metrics incomplete when statistics or lifecycle events are incomplete.

Complete scans may still mark genuinely absent containers as removed.

**Outcome:** Incomplete observations are no longer treated as authoritative inventory state. Destructive reconciliation is restricted to collections that satisfy the completeness requirements.

### 3.3 Scheduler and Collection Overlap

`DockerInventoryService` enforces an in-memory in-flight guard shared by manual and scheduled collection.

The scheduler also handles executor queue rejection. When submission is rejected, the corresponding scheduler state is removed and an eligibility warning is logged. This prevents a rejected task from permanently suppressing subsequent collection attempts.

The database lease entity remains a persistence model. It does not provide distributed collection coordination.

The documented deployment topology is therefore single-instance or externally coordinated.

**Outcome:** Manual and scheduled collection are protected against overlapping work within the application instance. Distributed scheduling coordination is not claimed.

### 3.4 Docker API-Version Negotiation

The previous fixed compatibility guard requiring the daemon's minimum API version to be below `1.44` was removed.

The client now:

1. Reads the daemon's reported API-version range.
2. Validates the supported range.
3. Calculates the intersection with the client's tested API set, `1.43` through `1.47`.
4. Uses the highest compatible version within that intersection.

For example, a daemon supporting API versions `1.44` through `1.57` can negotiate API version `1.47`.

Unsupported ranges, including ranges whose minimum version exceeds `1.47`, are rejected.

**Outcome:** Negotiation is based on the compatible intersection between the daemon's supported range and the client's tested API versions rather than the previous fixed minimum-version restriction.

### 3.5 Lifecycle Event Confidentiality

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

Unknown actions and command-bearing actions are normalized to `other`.

Raw command arguments are not persisted or returned through this collection path.

**Outcome:** Lifecycle event persistence retains normalized operational categories without retaining raw command arguments.

### 3.6 Docker Image Metadata

The collection path performs bounded Docker image inspection and persists metadata when the Docker daemon supplies it.

Collected fields include:

- Architecture.
- Operating system.
- Parent image.
- Configuration identity.

The Docker image ID remains the configuration identity used by the existing implementation.

Manifest document size is not substituted for Docker image content size in the corrected image-observation path.

**Outcome:** Image observations retain additional Docker-supplied metadata while preserving the existing image identity semantics and distinguishing image content size from manifest document size.

### 3.7 Dashboard Aggregation

The Docker overview now counts active containers and images rather than all historical observation rows.

Removed observations are excluded from active totals.

**Outcome:** Dashboard totals represent active inventory rather than cumulative historical observations.

---

## 4. Docker Collection Persistence Investigation and Correction

**Investigation date:** 29 December 2026  
**Affected area:** Docker lifecycle event persistence  
**Database correction:** V20

### 4.1 Observed Failure

Selecting **Collect now** returned a successful API envelope, but the nested `INVENTORY` collection run failed.

The Engine remained `HEALTHY`, while the collection run recorded:

- No incarnation ID.
- Zero requested records.
- Zero observed records.
- Zero failed records.
- No updated last successful inventory timestamp.

The backend reported PostgreSQL SQLState `22001`:

`value too long for type character varying(128)`

The distinction between the API envelope and the nested collection-run result was important. A successful HTTP/API response did not establish that the inventory collection and persistence operation had succeeded.

### 4.2 Root Cause

The investigation traced the failure to lifecycle event persistence.

The V19 implementation constructed event fingerprints by concatenating four fields with colons:

1. Epoch milliseconds.
2. Event type.
3. Actor ID.
4. Action.

A bounded diagnostic sample of 256 events contained 170 reconstructed keys exceeding the existing 128-character fingerprint column limit.

The action field could also exceed its original 64-character column limit.

The production exception did not identify the exact event that triggered the failure. However, the schema constraints and fingerprint construction reproduced the underlying length problem.

The investigation therefore established the schema and value-length incompatibility as the cause, without claiming that the exact production event had been identified.

### 4.3 V20 Correction

The correction includes:

- A V20 migration widening the non-null lifecycle action column to PostgreSQL `TEXT`.
- Matching persistence entity changes.
- New 64-character lowercase SHA-256 fingerprints.
- Fingerprint input represented as a UTF-8 JSON array containing the four event identity fields.
- Legacy fingerprint replay checks for existing events whose previous fingerprint fits within the existing column.
- Preservation of the existing event-time precision.
- Preservation of the incarnation/fingerprint uniqueness constraint.
- Failure logging containing Engine, run, and correlation IDs, exception class, and validated SQLState.

Failure logging does not expose SQL statements, parameters, event payloads, or raw exception text.

No historical fingerprint backfill is required. Existing event records remain intact.

### 4.4 Persistence and Error-Handling Implications

The application retains the distinction between:

- The collection API envelope.
- The nested collection-run result.
- The persisted inventory state.

A successful API response is not sufficient evidence of successful collection persistence.

The corrected implementation allows lifecycle actions longer than the previous column limit and replaces unbounded concatenated fingerprints with fixed-length SHA-256 values.

The separate investigation, including the collection/write sequence, root cause, migration changes, and test evidence, is documented in [Docker collection failure](docker/observability/DOCKER_COLLECTION_FAILURE.md).

**Outcome:** The V19 lifecycle event length limitation was corrected through V20 without rewriting historical migration records or requiring a fingerprint backfill.

---

## 5. Documentation Placement

The Docker and OCI documents were moved from:

`docs/milestones/milestone-four/`

to the M3 documentation structure:

`docs/milestones/milestone-three/`

The documents are now located at:

| Document | Location |
|---|---|
| Docker collection failure | [docker/observability/DOCKER_COLLECTION_FAILURE.md](docker/observability/DOCKER_COLLECTION_FAILURE.md) |
| Docker Engine verification | [docker/engine/DOCKER_ENGINE_VERIFICATION.md](docker/engine/DOCKER_ENGINE_VERIFICATION.md) |
| Docker observability architecture | [docker/architecture/DOCKER_OBSERVABILITY_ARCHITECTURE.md](docker/architecture/DOCKER_OBSERVABILITY_ARCHITECTURE.md) |
| Read-only OCI registry inventory | [docker/registry/OCI_REGISTRY.md](docker/registry/OCI_REGISTRY.md) |

The observability architecture title and availability/readiness terminology were also corrected to reflect M3 ownership and the implemented operational model.

**Outcome:** Docker Engine, observability, and OCI registry documentation now reside under the milestone that owns their implementation.

---

## 6. Environment Verification

### 6.1 Docker Engine and Windows Docker Gateway

The local Windows Docker Desktop environment was used to verify Engine connectivity and inventory access.

The environment included:

| Component | Verified configuration |
|---|---|
| Docker Desktop Engine | `29.10.1` |
| Local gateway endpoint | `https://127.0.0.1:23760` |
| Gateway forwarding | Docker Desktop named pipe |
| Transport security | HTTPS with mutual TLS |
| Server authentication | Server certificate validation |
| Client authentication | Client certificate authentication |
| Docker daemon API | `1.57` |
| NeuroForge negotiated API | `1.47` |

The versioned Docker events endpoint returned HTTP `200`.

#### Gateway allowlist correction

The gateway's initial allowed-client certificate thumbprint was incorrect.

The configured thumbprint was corrected, and the gateway was freshly restarted.

After the correction:

1. Engine registration through the NeuroForge UI succeeded.
2. The connection reached `ACTIVE`.
3. Health reported `HEALTHY`.
4. Read-only inventory inspection succeeded.
5. The local containers and images appeared in NeuroForge.

The observed inventory contained:

- 10 containers.
- 14 images.

Docker Engine health and inventory collection succeeded after the gateway correction.

The subsequent lifecycle persistence investigation identified the separate V19 schema limitation described in Section 4. Connectivity and successful collection initiation must therefore remain distinct from successful persistence.

The gateway configuration, certificate setup, registration, and connectivity investigation are documented in [Docker Engine verification](docker/engine/DOCKER_ENGINE_VERIFICATION.md).

### 6.2 OCI Registry Integration

The local Docker Distribution registry was registered and inspected through NeuroForge.

| Property | Verified value |
|---|---|
| Endpoint | `http://localhost:5000` |
| Container | `nexus-local-registry` |
| Volume | `nexus-registry-data` |
| Registry type | `OCI_GENERIC` |
| Connection status | `ACTIVE` |
| Health | `HEALTHY` |
| Repository discovery | 1 repository |
| Tag discovery | 1 tag |
| Manifest discovery | 3 manifests |

The registry `/v2/` endpoint returned HTTP `200`.

Anonymous loopback access was explicitly approved for this local registry configuration.

Tag discovery completed successfully with four observations.

The repository `neuroforge-jenkins-agent` was associated with its source repository through the application UI. The resulting association was verified as `ACTIVE`.

**Outcome:** The local OCI registry connection, health check, repository discovery, tag discovery, manifest discovery, and repository association were demonstrated.

### 6.3 Jenkins Agent Image Provenance

The Jenkins agent image was manually built and pushed to the local registry.

The recorded artifact evidence includes:

| Artifact | Digest |
|---|---|
| Image index | `sha256:cb2a33c13295cb6da364e6e50904d56fe24029b1171f6c2826dcfae1cd2cab52` |
| Platform manifest | `sha256:0b69c93dfba0ad26c45aa8580855f64f9a1a79c2eb09e069e332b9af58715ba8` |
| Config | `sha256:9784d6fb98c1a93facad9306b2b1201789c646d7a96c7305317ec4feeb284d4f` |
| Attestation manifest | `sha256:cda05a724ddabc033edff66779e85c89e7c36dcc99190298cc61059d07ed8e92` |
| Provenance document | `sha256:cb562951adb35af4a59b58c4c0172d92d37206fa750efed1ffdf0a64b415c353` |

BuildKit SLSA provenance v1 records the following build information:

| Field | Recorded value |
|---|---|
| Source repository | `https://github.com/lingarobotics/neuroforge-nexus.git` |
| Revision | `96c550323fccbfd1431adb3492b38757cac113c5` |
| Context | `.` |
| Dockerfile | `jenkins-agent` |
| Platform | `linux/amd64` |
| Base image | `jenkins/inbound-agent:jdk25` |

Five digest checks passed, and provenance digest integrity was verified.

This establishes digest integrity for the recorded artifacts. It does not establish cryptographic signature verification.

**Provenance boundary:** The image was manually built and published. It is Jenkins infrastructure and must not be represented as an automated NeuroForge application CI publication or as proof of an application BuildAttempt-to-image publication workflow.

---

## 7. Automated Validation

### 7.1 Backend Targeted Test Suite

**Command:**

```powershell
mvn -f backend/pom.xml test "-Dtest=DockerEngineApprovalTest,DockerEngineMtlsTest,DockerEngineReaderFactoryTest,DockerInventoryServiceTest,DockerObservabilityTest,RegistryInventoryTest,RegistryTransportTest,ExecutionEvidenceTest" "-Dm3.postgres=false"
```

**Results:**

| Metric | Result |
|---|---:|
| Tests run | 42 |
| Passed | 42 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |

**Outcome:** All 42 tests in the targeted suite passed.

### 7.2 Full Backend Verification

**Command:**

```powershell
mvn -f backend/pom.xml verify "-Dm3.postgres=false"
```

**Results:**

| Metric | Result |
|---|---:|
| Tests run | 196 |
| Passed | 193 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 3 |
| Maven verification | Succeeded |

Three PostgreSQL-related tests were skipped because `-Dm3.postgres=false` was supplied.

**Outcome:** Maven verification succeeded with no test failures or errors. The three skipped PostgreSQL tests were not validated by this run.

### 7.3 Docker Gateway Tests

**Command:**

```powershell
dotnet test gateway/NeuroForge.DockerGateway.Tests/NeuroForge.DockerGateway.Tests.csproj
```

**Results:**

| Metric | Result |
|---|---:|
| Passed | 19 |
| Failed | 0 |
| Skipped | 0 |

**Outcome:** All 19 Docker Gateway tests passed.

### 7.4 Angular Production Build

**Command:**

```powershell
Set-Location frontend; npm.cmd run build
```

**Result:**

- Angular production build succeeded.
- Application bundles were generated successfully.

**Outcome:** The frontend compiled successfully in production build mode.

### 7.5 Docker Persistence Correction Tests

The lifecycle event persistence correction was tested separately.

The test investigation included:

1. Correcting the initial Docker API mock fixture to advertise a compatible minimum API version.
2. Re-running both tests in `DockerInventoryServiceTest`, which passed after the fixture correction.
3. Reproducing the failed write and transaction rollback using H2 in PostgreSQL compatibility mode with the original V19 action-column width.
4. Applying the V20 SQL in the test.
5. Confirming collection success with a 147-character action.
6. Reproducing SQLState `22001` through a separate write using the 236-character legacy fingerprint.
7. Testing mixed-format replay behavior.
8. Testing deterministic and distinct fingerprints.
9. Testing allowlisted event attributes.
10. Verifying persisted collection-run status and Engine samples.

The Docker client was mocked during this persistence investigation.

The separate persistence investigation reported:

| Metric | Result |
|---|---:|
| Tests run | 179 |
| Passed | 176 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 3 |

PostgreSQL Testcontainers tests were disabled for that run.

**Outcome:** The application-side correction and its local test coverage demonstrate the original length failure and the corrected write behavior. They do not replace a live PostgreSQL integration run with Testcontainers enabled.

---

## 8. Audit Findings and Evidence Summary

The audit produced the following implementation and verification outcomes.

| Area | Finding | Evidence status |
|---|---|---|
| API response security | Explicit DTO mapping excludes sensitive nested fields | Implemented and reviewed |
| Container inventory | Completeness-aware collection and removal reconciliation | Implemented and tested |
| Collection scheduling | In-flight guard and queue-rejection recovery | Implemented and tested |
| Docker API negotiation | Compatible API intersection from tested client range | Implemented and tested |
| Lifecycle events | Allowlisted action normalization | Implemented and tested |
| Image metadata | Bounded inspection and Docker-supplied metadata | Implemented and tested |
| Dashboard counts | Active inventory excludes removed observations | Implemented |
| Lifecycle persistence | V20 action-column and fingerprint correction | Implemented and separately tested |
| Windows gateway | mTLS connectivity and Docker named-pipe forwarding | Live environment verified |
| Docker Engine | Registration, health, and read-only inventory | Live environment verified |
| OCI registry | Connection, health, repository, tag, and manifest discovery | Live environment verified |
| Repository association | Jenkins agent image repository association | UI operation verified |
| Jenkins agent provenance | BuildKit provenance and digest integrity | Manually published artifact verified |
| Backend targeted suite | 42 passed | Automated validation |
| Full backend verification | 193 passed, 3 skipped | Automated validation |
| Docker Gateway | 19 passed | Automated validation |
| Angular production build | Succeeded | Automated validation |
| Persistence correction suite | 176 passed, 3 skipped | Separate automated validation |

### 8.1 Verification Boundaries

The following distinctions are important when interpreting the audit:

- A successful API envelope does not prove that the nested inventory run succeeded.
- A healthy Engine connection does not prove that every inventory persistence operation succeeded.
- A complete inventory scan and a partial scan have different reconciliation authority.
- A registry manifest observation does not establish which CI execution produced the image.
- Digest integrity checks do not establish cryptographic signature verification.
- A manually published Jenkins infrastructure image does not establish automated application image publication.
- H2 compatibility-mode persistence tests do not replace PostgreSQL Testcontainers verification.
- A successful Maven verification with PostgreSQL tests disabled does not establish that those skipped tests passed.

These boundaries are retained so that implementation status is not overstated.

---

## 9. Conclusion

The M3 audit confirms implementation and verification work across Docker Engine connectivity, the Windows Docker Gateway, Docker observability, lifecycle event handling, and OCI registry integration.

The review corrected issues involving API response boundaries, inventory completeness, scheduler behavior, Docker API negotiation, lifecycle event confidentiality, image metadata collection, and dashboard aggregation.

The separate Docker persistence investigation identified the lifecycle event length limitation in the V19 schema and introduced the V20 migration and bounded fingerprint implementation. The correction was exercised against the original failure condition and verified through application-side tests.

The Windows environment demonstrated successful Docker Engine connectivity through the mTLS gateway, Engine registration, healthy connection status, and read-only inventory collection. The local OCI registry demonstrated successful connection, health checks, repository and tag discovery, manifest discovery, and repository association.

The Jenkins agent image was manually published and its recorded artifact digests and BuildKit provenance integrity were checked. This remains separate from automated NeuroForge application CI publication.

Automated validation reported:

- 42 of 42 targeted backend tests passed.
- Full backend verification succeeded with 193 passed and 3 PostgreSQL-related tests skipped.
- 19 of 19 Docker Gateway tests passed.
- Angular production build succeeded.
- The separate persistence investigation reported 176 passed and 3 skipped.

The audit therefore establishes the completed engineering work and the specific verification evidence available at the stated inspection baseline. It also preserves the limitations of the test environment and the distinction between live integration evidence, automated tests, and manually produced artifacts.

**Final assessment:** Docker Engine integration, gateway connectivity, Docker observability, and read-only OCI registry inventory are implemented and supported by recorded verification evidence. The lifecycle persistence correction is implemented and separately tested. The evidence in this report should not be extended to imply automated application image publication, cryptographic signature verification, or deployment execution that was not demonstrated by this audit.

---

**End of M3 Audit and Finalization Report.**