# M3 Backend and Database

This guide follows an M3 request through Spring services, integration clients, persistence, and PostgreSQL. It describes the current backend architecture and the relationship between the historical and current database models.

Use the [M3 Schema Reference](M3_SCHEMA_REFERENCE.md) for individual tables, columns, foreign keys, checks, unique constraints, indexes, and triggers. The [M3 Integrations and API](M3_INTEGRATIONS_AND_API.md) guide covers provider calls and request contracts. The [M3 Security and Local Setup](M3_SECURITY_AND_SETUP.md) guide describes configuration, authorization, credential handling, and local connectivity.

## 1. Which schema serves a request?

The current M3 package under [backend/src/main/java/com/neuroforge/nexus/cicd](../../../backend/src/main/java/com/neuroforge/nexus/cicd/) maps **38 current entity tables introduced across V15–V21**.

The 14 UUID tables established by V9 and V10 remain in the same `neuroforge` schema. Together, these form 52 M3 tables across the V9–V21 migration history.

Similar names can describe different storage models. For example, querying `ci_builds` will not retrieve the builds shown by the current dashboard. The current dashboard reads `cicd_builds` and `cicd_build_attempts`.

[application.yml](../../../backend/src/main/resources/application.yml) configures:

| Setting | Configuration |
|---|---|
| Flyway | Enabled |
| Migration location | `classpath:db/migration` |
| Default schema | `neuroforge` |
| Hibernate DDL mode | `validate` |
| Open Session in View | Disabled |

V1–V8 remain the frozen M1/M2 baseline. Shared foundations include `users`, `projects`, and `update_updated_at()` from V1.

Hibernate validation checks entity mappings against the available schema. It does not establish that every migration has been applied to every environment or that every database-level behavior has been exercised.

### 1.1 Migration history

The V9–V15 checksums below come from an earlier read-only comparison of `neuroforge.flyway_schema_history` in the `neuroforge` and `neuroforge_m3_new` databases. Both recorded V9–V15 successfully and in order.

V16–V21 were not included in that comparison. Their checksums and application status for any database are not established by that earlier evidence.

| Migration file | Checksum | Effect |
|---|---:|---|
| `V9__milestone3_cicd_pipeline.sql` | `-1169362351` | Creates 13 UUID tables, including `project_repositories`, `ci_builds`, `ci_test_results`, and global environment seeds. |
| `V10__cicd_remediation.sql` | `-840851286` | Adds `ci_production_approvals` and rollback branch and pull-request URL fields. |
| `V11__cicd_lifecycle_hardening.sql` | `0` | Empty, zero-byte migration that was already applied. Contains no DDL or data changes. |
| `V12__allow_pending_provider_execution_identity.sql` | `-836279990` | Relaxes `ci_builds.provider_execution_id` so a pending execution can lack an ID. |
| `V13__cicd_correlation_and_recovery.sql` | `-2104607209` | Backfills a required unique build correlation UUID and adds legacy approval reservation and idempotency fields. |
| `V14__align_cicd_entity_schema.sql` | `-1015196457` | Extends legacy repositories, deployments, rollback history, webhook events, and approvals. The new UUID references do not have corresponding new foreign-key declarations. |
| `V15__milestone3_cicd_devops_platform.sql` | `-913652380` | Creates the separate current CI/CD entity model. Does not rename or drop legacy tables, copy legacy data, convert PATs, or migrate legacy approvals. |
| `V16__standalone_code_analysis_and_docker_engine.sql` | Not checked in the earlier comparison | Adds standalone analysis runs and Docker Engine connections. Allows SonarQube analyses to originate from either a build attempt or standalone run. |
| `V17__analysis_execution_and_artifact_provenance.sql` | Not checked in the earlier comparison | Adds analysis/build-attempt evidence links, authenticated SonarQube task identity, approved OCI publication records, and image manifest verification time. |
| `V18__docker_observability_d1_transport.sql` | Not checked in the earlier comparison | Adds Docker Engine endpoint, API negotiation, monitoring, credential-generation, and capability metadata. |
| `V19__docker_observability_d3_to_d7.sql` | Not checked in the earlier comparison | Adds Docker Engine incarnations, collection runs and leases, container/image observations, metrics, lifecycle events, image provenance links, and build evidence. Also adds image retention metadata. |
| `V20__docker_lifecycle_event_action_text.sql` | Not checked in the earlier comparison | Widens the Docker lifecycle event `action` column from `VARCHAR(64)` to `TEXT`. |
| `V21__oci_registry_inventory.sql` | Not checked in the earlier comparison | Adds registry connection metadata and five read-only OCI inventory tables for repositories, manifests, tags, collection runs, and local-image matches. |

**Preserve the entire migration sequence.**

An earlier local Git snapshot (`874cbc5`) already contains the empty V11 migration blob. The reason for its original emptiness remains unknown. Its filename does not establish which changes were intended. Do not replace, remove, or reinterpret this historical migration without verified evidence.

V15 coexists with V9–V14 by using distinct table names. Coexistence does not make the legacy and current data interchangeable.

The earlier PostgreSQL history comparison established V9–V15 only. It did not establish that V16–V21 have been applied to any database. Inspect each target database's Flyway history separately before reporting its migration state.

### 1.2 Additive schema model after V15

V15 remains the foundation of the current CI/CD entity model. V16–V21 extend that model without replacing the V9–V14 UUID schema or converting its data.

| Version | New tables | Principal additions |
|---|---|---|
| V16 | `code_analysis_runs`, `docker_engine_connections` | Standalone analysis lifecycle and approved Docker Engine connection records. |
| V17 | `cicd_publications` | Build-attempt evidence context, SonarQube task ownership, OCI publication verification, and manifest evidence. |
| V18 | None | Docker transport, negotiated API, monitoring, health, and credential-generation fields. |
| V19 | `docker_engine_incarnations`, `docker_collection_runs`, `docker_collection_leases`, `docker_containers`, `docker_local_images`, `docker_container_executions`, `docker_container_metric_samples`, `docker_engine_metric_samples`, `docker_lifecycle_events`, `docker_image_artifact_links`, `cicd_image_build_evidence` | Engine identity, inventory, collection status, resource observations, event fingerprints, image provenance, and retention metadata. The persisted lease model is not used by the current scheduler. |
| V20 | None | Widens the lifecycle action column to `TEXT`. |
| V21 | `registry_repositories`, `registry_manifests`, `registry_tags`, `registry_runs`, `registry_matches` | Read-only OCI inventory and local-image matching, plus registry provider metadata. |

The 38 current entity tables span the V15–V21 model. The complete inventory and individual database definitions belong in the [M3 Schema Reference](M3_SCHEMA_REFERENCE.md).

## 2. How Spring divides the work

The M3 backend uses a layered package structure. Controllers expose request contracts, services coordinate operations and persistence, integration clients communicate with external providers, and repositories implement database access.

| Package | Responsibility and handoff |
|---|---|
| `api` | Authenticated controllers expose CI/CD, standalone code-analysis, Docker Engine/observability, and OCI registry contracts. `CicdWebhookController` accepts provider-specific raw request bodies separately. Controllers map persistence objects to response DTOs. |
| `config` and `security` | `CicdProperties` supplies settings. `CicdAccessService` checks actors and project access. Encryption, destination validation, webhook routing, and gateway security boundaries are covered in [M3 Security and Local Setup](M3_SECURITY_AND_SETUP.md). |
| `service` | `ProviderConnectionService`, `PipelineService`, `BuildExecutionService`, and `DeploymentAndReleaseService` own CI/CD operations. `EvidenceReconciler` links provider artifacts to SonarQube and OCI evidence. `CicdDashboardService` aggregates stored outcomes. Docker services coordinate Engine registration, inventory, metrics, and lifecycle persistence. Registry services coordinate OCI discovery and inventory. |
| `integration` | GitHub installation and repository logic lives alongside the GitHub client. Jenkins is called by execution services. SonarQube's `CodeAnalysisService` schedules approved analysis-only pipelines and owns report access. Docker Engine uses an approved HTTPS reader. Registry services own OCI transport and inventory. |
| `domain` and `repository` | Thirty-eight current JPA entities across V15–V21, together with `CicdEnums`. Spring Data repositories implement lookups, locking, and aggregate queries. `ContainerImageRepositoryRepository` stores project associations, while `ContainerImageRepositoryJpa` stores individual images. |

### 2.1 Audit and correlation identifiers

`CicdAuditService.record` writes the shared audit log with actor, action, target, metadata, and a fresh audit correlation ID.

A build attempt UUID can appear in audit metadata, but the following identifiers serve different purposes:

- **Audit correlation ID:** identifies an audit record.
- **API request ID:** identifies an HTTP request or request-processing context.
- **Execution correlation UUID:** identifies a CI/CD execution attempt across provider operations and reconciliation.

Do not treat these identifiers as interchangeable or assume that one can reconstruct another.

## 3. Following a request through the V15 core

The following diagram shows selected V15 relationships. It is not the complete M3 ER model. The [schema reference](M3_SCHEMA_REFERENCE.md) includes the remaining user, project, provider, Docker, and registry relationships.

```mermaid
erDiagram
    projects ||--o{ repository_integrations : owns
    github_app_installations |o--o{ repository_integrations : authorizes
    repository_integrations ||--o{ pipeline_configurations : scopes
    pipeline_configurations ||--o{ pipeline_revisions : versions
    pipeline_configurations ||--o{ cicd_builds : groups
    cicd_builds ||--o{ cicd_build_attempts : retains
    cicd_build_attempts ||--o{ sonarqube_analyses : associates
    cicd_build_attempts |o--o{ container_images : links
    cicd_build_attempts ||--o{ cicd_deployments : supplies
    container_images |o--o{ cicd_deployments : identifies
    cicd_environments ||--o{ cicd_deployments : targets
    cicd_deployments ||--o{ deployment_approvals : receives
    cicd_deployments ||--o{ cicd_releases : records
    cicd_releases ||--o{ cicd_rollbacks : targets
```

Across the 19 V15 entities, 281 field and join-column names correspond to V15 columns through annotations or conventional snake-case mapping. This is a static comparison, not runtime verification. It does not cover V16–V21 or prove that every type and relationship is valid in a running database.

Examples:

- `CicdBuildAttempt.build` maps to `build_id`.
- `correlationUuid` maps to `correlation_uuid`.
- Configuration schemas, input maps, and webhook payloads use JSONB.
- V15 execution timestamps use `TIMESTAMP`, while legacy tables use `TIMESTAMPTZ`.
- GitHub discovery interprets the local creation time in the JVM's default zone before deriving an instant.

These differences matter when comparing records across the legacy and current models.

## 4. From a project to an execution

### 4.1 Repository registration

`GitHubIntegrationService.registerRepository` records the project, responsible employee, registering actor, PM owner, optional supervisor, and contributors.

The GitHub repository identifier is stored as a string. V15 makes `(provider_type, external_repo_id)` globally unique. The internal primary key remains `id`.

### 4.2 Pipeline configuration

`PipelineService.create` requires an active repository in the project.

- Optional SonarQube and image repository references must belong to that project.
- Jenkins requires an active Jenkins connection.
- GitHub execution uses the repository's installation connection.

Creation writes revision 1 in a disabled `PENDING_APPROVAL` state.

Editing increments the revision, disables execution, and returns the configuration to pending approval. `saveRevision` copies branch, workflow/job, folder, input schema, defaults, quality policy, and change information. It omits optional artifact and analysis association IDs.

An administrator approves the configuration and latest revision and can enable it immediately.

### 4.3 Triggering an execution

`BuildExecutionService.triggerBuild` checks:

- Active project access.
- The actor's operating role.
- Approved and enabled pipeline configuration.
- Active repository state.

Supplied inputs override defaults. Only the configured `required` list is checked for missing or blank values. A nonblank branch override replaces the configured branch.

The new logical build receives the next number within its pipeline.

### 4.4 Attempt creation and provider dispatch

`createAndPersistAttempt` assigns an attempt number, UUID, execution provider, and input parameters.

It calls `saveAndFlush` before dispatch and sets the parent build's `latestAttemptId`.

The provider call still occurs inside the surrounding transaction. A flush is not an independent commit. An outward provider call and a database commit can therefore have different outcomes.

For example, the provider may accept a dispatch while the surrounding database transaction later fails. The resulting uncertainty must be reconciled rather than interpreted as a confirmed failure or success.

### 4.5 What constitutes a new attempt?

`rerunBuild` locks the parent using `findByIdForUpdate`, checks operating authority and approved enablement, rejects an active latest attempt or unresolved dispatch, keeps the branch, reuses prior input parameters, and creates a fresh UUID under the same logical build.

It dispatches again using the pipeline entity.

There is no attempt-to-revision foreign key, immutable workflow snapshot, or second call to the trigger path's required-input merge. Historical reconciliation also reads the linked configuration.

A rerun is therefore a new execution attempt under the current linked pipeline configuration, not a replay of an immutable configuration snapshot.

### 4.6 Attempt identity and persistence fields

| Identity or field | Meaning and enforcement |
|---|---|
| `cicd_builds.id` / `build_number` | Global row key and per-pipeline number. A unique pair protects the latter. Concurrent max-plus-one allocations can conflict. |
| `latest_attempt_id` | Nullable scalar maintained by the service. V15 declares no FK or same-parent check. `syncParentBuildStatus` updates the parent for a matching or absent pointer. Cancellation writes the parent directly. |
| `build_id, attempt_number` / `correlation_uuid` | Unique pair and separately unique string. The service generates a UUID. SQL does not validate UUID format. |
| `github_run_id` / `github_run_attempt` | Nullable external run and provider retry number. `github_run_id` has a non-unique index. The service checks existing claims and locks the unchanged local attempt. |
| `jenkins_queue_id` / `jenkins_build_number` | Nullable queue and job execution references. The queue index is non-unique. The job comes from the pipeline. |
| `dispatch_status` / `status` | Provider acceptance and execution are independent. Allowed values are checked separately. The database permits combinations the service would normally avoid. |
| `started_at`, `completed_at`, `duration_seconds` | Local timestamps and elapsed seconds. Dispatch can set start time before provider execution. |
| `recovered_by`, `recovered_at`, `failure_reason`, `last_reconciled_at` | Recovery attribution, operator note or error, and reconciliation timestamp. A timestamp alone cannot establish a provider result. |

## 5. Polling, fetch strategy, and dashboard reads

### 5.1 CI/CD reconciliation

`NexusApplication` enables scheduling.

`CicdReconciliationScheduler` selects attempt IDs in:

- `QUEUED`
- `IN_PROGRESS`
- `OUTCOME_UNKNOWN`

The selection is ordered by ID. Each attempt is processed separately. One failure is logged by exception class and does not stop later attempts. The fixed delay defaults to 30 seconds after a pass.

`CicdBuildAttemptRepository.findReconciliationTarget` projects project and provider information.

- The GitHub fetch graph follows the repository, installation, and connection.
- Jenkins loads the pipeline connection.
- `PipelineConfiguration` leaves optional SonarQube and image associations lazy.

These choices limit the joins implicated in the earlier PostgreSQL target-list failure. Attempt responses are mapped to DTOs within service transactions.

See `CicdFetchPlanTest` and `CicdReconciliationSchedulerTest` for the corresponding coverage.

### 5.2 Dashboard aggregation

`CicdDashboardService.getProjectDashboard` groups **logical builds** by status and provider.

- Success percentage divides successful builds by all builds.
- Active executions combine queued and in-progress rows.
- Unknown outcomes are reported separately.
- `averageLatestDuration` joins through the latest attempt pointer and averages non-null durations.
- Empty averages and empty success rates yield zero.
- Quality counts summarize analysis rows.
- Deployment counts group by environment.
- Image, release, and rollback totals count persisted records.

Dashboard totals are therefore derived from persisted records and their current relationships. They are not independent proof of successful provider execution.

## 6. Standalone SonarQube analysis

`CodeAnalysisService` accepts an approved analysis-only pipeline whose project, source repository, SonarQube association, and branch agree. Custom commands are rejected.

The standalone run is correlated to its build attempt. `EvidenceReconciler` reads the Jenkins artifact's SonarQube task identity, binds it to the configured server, and polls Compute Engine completion.

The analysis report view reads completed-run information on demand. It is not a stored snapshot of all SonarQube project data at analysis time.

See:

- [SonarQube Integration](sonarqube/SONARQUBE_INTEGRATION.md)
- [SonarQube Analysis Reports](sonarqube/SONARQUBE_ANALYSIS_REPORTS.md)

The source implementation and automated tests do not, by themselves, establish that a live end-to-end analysis has completed successfully in every environment.

## 7. Docker Engine integration

### 7.1 Connection and transport boundary

Docker Engine integration is separate from OCI registry integration.

The backend Docker reader accepts only an active, approved `REMOTE_TLS` connection. It fails closed for `LOCAL_TCP` and `ISOLATED_RUNNER`.

Docker API negotiation selects a mutually supported version from the tested client range 1.43–1.47.

The optional Windows Docker Gateway is a separate .NET process. It:

- Listens on loopback HTTPS.
- Requires mutual TLS.
- Forwards only allowlisted read-only Docker API `GET` requests.
- Uses the Docker Desktop named pipe as its local Engine transport.
- Removes `Config.Env`, `Config.Cmd`, and `Config.Entrypoint` from container inspection responses.

The gateway is not started by the application Compose topology. It has its own certificate, trust, allowlist, and process lifecycle.

The verified local gateway endpoint is `https://127.0.0.1:23760`. This is a verified local environment endpoint, not a universal deployment default.

See [Docker Engine Verification](docker/engine/DOCKER_ENGINE_VERIFICATION.md) and [M3 Security and Local Setup](M3_SECURITY_AND_SETUP.md#docker-engine-connectivity-and-gateway-security).

### 7.2 Inventory collection behavior

The reader persists at most 2,000 containers and marks the scan incomplete at that limit.

Important implementation boundaries:

- Container-removal reconciliation is skipped at the container cap.
- The Docker API request does not send a daemon-side item limit. The full response is materialized before the reader applies its local limit.
- Statistics are requested for at most 100 running containers.
- Lifecycle events cover a 60-second window.
- A batch of 256 lifecycle events is treated as potentially truncated.
- The image list is also fully materialized.
- Each listed image is inspected without an explicit image-count cap.

The collection behavior is not a single all-or-nothing snapshot.

If collection is partial because of truncated events or failed observations, the current source still updates observed containers and images. Image-removal reconciliation is not guarded by the container limit or the overall partial status.

Consequently, an incomplete collection must not be described as a complete inventory snapshot. The exact reconciliation behavior for each resource type matters when interpreting missing observations.

### 7.3 Image identity and metadata

Docker image configuration identity and OCI manifest digest represent different concepts.

Docker image inspection can provide bounded metadata such as architecture, operating system, parent image, and configuration identity. The Docker image ID remains the configuration identity. A registry manifest digest is a separate registry-side artifact identity.

Manifest document size must not be presented as Docker image content size.

### 7.4 Dashboard behavior

Docker dashboard counts reflect active containers and images. Removed observations are excluded from active counts.

A healthy Engine connection does not prove that every inventory collection, image inspection, statistics request, or lifecycle-event persistence operation succeeded.

## 8. Docker observability, scheduling, and lifecycle persistence

### 8.1 Scheduled collection

The Docker scheduler runs every 60 seconds by default and purges container metric samples older than seven days.

The inventory service and scheduler use in-memory overlap guards. The persisted `docker_collection_leases` table is not used for coordination. This is not distributed scheduling.

The deployment therefore assumes a single active collection coordinator or external coordination where multiple application instances are used.

### 8.2 Worker-pool behavior

The worker pool uses `ThreadPoolExecutor.DiscardPolicy`.

When its bounded queue is full, `submit` can silently discard the task. The `RejectedExecutionException` handler therefore does not run for that discarded submission, and the scheduler's in-flight Engine ID may remain set.

This is a current implementation risk. It must not be described as reliable queue-rejection recovery.

The behavior contradicts the queue-rejection recovery described in the earlier [M3 Audit and Finalization Report](M3_AUDIT_AND_FINALIZATION_REPORT.md). The current executor configuration and scheduler code are the source of truth for current behavior.

### 8.3 Capability reporting and collection boundaries

`DockerEngineCapabilities.defaultForApi` reports every modeled capability as supported without probing it.

The reader has a disk-usage method, but the current collection cycle does not call it.

Lifecycle action normalization uses an allowlist of known categories and maps unrecognized actions to `other`. The collector's normalization rules must be distinguished from the database column's maximum storage capacity.

### 8.4 Lifecycle event persistence

V19 introduced lifecycle-event persistence, including event identity and fingerprint fields. V20 widened the persisted `action` column from `VARCHAR(64)` to PostgreSQL `TEXT`.

The database change removes the former column-width restriction. It does not, by itself, guarantee that every raw Docker event action is stored unchanged. The current collector still applies action normalization before persistence.

Lifecycle fingerprints are generated from event identity fields and used for replay and duplicate detection. The persistence design must preserve event identity and uniqueness behavior without assuming that a wider action column changes the normalization policy.

See [Docker Observability Architecture](docker/architecture/DOCKER_OBSERVABILITY_ARCHITECTURE.md) for the broader collection and persistence design.

## 9. OCI registry inventory and publication evidence

### 9.1 Separate workflows

The M3 registry implementation contains two distinct concerns:

1. **OCI registry inventory:** read-only discovery of repositories, tags, and immutable manifests through registry connections.
2. **Publication and build evidence:** records associated with CI/CD publication workflows and build-attempt provenance.

V21 adds registry inventory tables. It does not turn registry discovery into an image publication workflow.

The registry inventory model includes:

- `registry_repositories`
- `registry_manifests`
- `registry_tags`
- `registry_runs`
- `registry_matches`

Registry provider metadata is maintained through the existing provider-connection model.

### 9.2 Read-only inventory

Registry services discover and persist bounded repository, tag, and manifest observations. They also record collection runs and local-image matches.

The inventory workflow does not publish images, delete registry objects, deploy images, trigger builds, or copy artifacts between registries.

A successful registry health probe does not establish that every repository, tag, or manifest has been discovered. Bounded discovery and incomplete scans must be interpreted according to the collection result.

See [OCI Registry Integration](docker/registry/OCI_REGISTRY.md).

### 9.3 Publication and provenance

The separate publication workflow and evidence model are associated with CI/CD execution and artifact provenance.

`cicd_publications`, image manifest verification metadata, build-attempt evidence, and image artifact links must be interpreted in the context of the specific publication and reconciliation workflow.

A registry manifest digest is not interchangeable with a Docker image configuration ID. A recorded digest or successful lookup also does not establish cryptographic signature verification unless a signature-verification mechanism has actually been executed.

See [M3 Registry Publication](docker/registry/M3_REGISTRY_PUBLICATION.md).

## 10. Where database enforcement ends

Database constraints protect selected invariants. They do not implement the full application lifecycle.

### 10.1 V15 enforcement boundaries

V15 declares:

- 74 foreign keys.
- 30 value checks.
- 27 explicit indexes.
- 11 timestamp triggers.

These counts describe V15 only. Later migration versions add their own schema definitions and must be counted separately.

No V15 trigger dispatches a provider job, validates an image digest, advances an execution lifecycle, or synchronizes a parent build.

### 10.2 Discovery modes

`CicdEnums.DiscoveryMode` contains three values.

V15 accepts:

- `AUTOMATIC` and `MANUAL_FALLBACK` on pipelines.
- `AUTOMATIC` and `MANUAL_VERIFIED` on SonarQube and registry associations.

A shared Java enum does not guarantee that every value is valid for every database column. The migration-defined check constraint remains authoritative.

### 10.3 Uniqueness and association assumptions

- `pipeline_revisions(pipeline_id, revision_number)` lacks a uniqueness guarantee. It has a non-unique index.
- `sonarqube_analyses.ce_task_id` lacks uniqueness. A singular task lookup assumes a resolvable association.
- Legacy approval reservation columns do not protect V15 `deployment_approvals`.
- V15 permits multiple approvals per deployment.
- V15 permits optional image references and nullable expected digests.

The application service may enforce stricter rules than the database. Those rules should not be described as database constraints.

### 10.4 Persistence is not provider execution

A persisted row establishes that the application recorded data. It does not independently prove that:

- A provider accepted a request.
- A provider completed an execution.
- A webhook was delivered and authenticated.
- A Docker inventory represents a complete snapshot.
- A lifecycle event was observed without truncation.
- A registry scan discovered every artifact.
- An image digest was cryptographically verified.

For operational decisions, correlate the persisted records with provider state, collection status, execution evidence, and the relevant verification result.

## 11. Related documentation

| Document | Responsibility |
|---|---|
| [M3 Integrations and API](M3_INTEGRATIONS_AND_API.md) | API contracts, provider integration behavior, and request/response semantics. |
| [M3 Security and Local Setup](M3_SECURITY_AND_SETUP.md) | Local prerequisites, identity, authorization, credentials, gateway security, and connection setup. |
| [M3 Schema Reference](M3_SCHEMA_REFERENCE.md) | Current table inventory, columns, relationships, constraints, indexes, and triggers. |
| [M3 Verification and Traceability](M3_VERIFICATION_AND_TRACEABILITY.md) | Tests, verification procedures, outcomes, and evidence limitations. |
| [M3 Implementation Overview](M3_IMPLEMENTATION_OVERVIEW.md) | M3 feature scope and implementation lifecycle. |
| [M3 Architecture Decision Record](M3_ARCHITECTURE_DECISION_RECORD.md) | Historical architectural decisions and their rationale. |
| [M3 Audit and Finalization Report](M3_AUDIT_AND_FINALIZATION_REPORT.md) | Recorded implementation audit and verification findings. |