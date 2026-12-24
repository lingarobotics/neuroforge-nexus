# M3 backend and database

This guide follows a request from Spring to PostgreSQL. Use the [schema reference](M3_SCHEMA_REFERENCE.md) for individual foreign keys, checks, unique constraints, indexes and triggers. The [integration guide](M3_INTEGRATIONS_AND_API.md) covers provider calls and request contracts.

## Which schema serves a request?

The [M3 package](../../../backend/src/main/java/com/neuroforge/nexus/cicd/) maps **19 V15 tables**. The 14 UUID tables established by V9 and V10 remain in the same `neuroforge` schema. Similar names describe different storage models. For example, querying `ci_builds` will miss builds shown by the current dashboard, which reads `cicd_builds` and `cicd_build_attempts`.

[application.yml](../../../backend/src/main/resources/application.yml) defaults to Flyway enabled, `classpath:db/migration`, schema `neuroforge`, Hibernate `ddl-auto: validate` and Open Session in View disabled. V1–V8 remain frozen. The shared foundations include `users`, `projects` and `update_updated_at()` from V1.

### Migration history

The checksums below come from the earlier read-only comparison of `neuroforge.flyway_schema_history` in `neuroforge` and `neuroforge_m3_new`. Both recorded these versions successfully in order. This is historical evidence for those two installations. Check the history of each other environment independently.

| [Migration file](../../../backend/src/main/resources/db/migration/) | Checksum | Effect |
|---|---:|---|
| `V9__milestone3_cicd_pipeline.sql` | -1169362351 | Creates 13 UUID tables, including `project_repositories`, `ci_builds`, `ci_test_results` and global environment seeds. |
| `V10__cicd_remediation.sql` | -840851286 | Adds `ci_production_approvals` and rollback branch and pull-request URL fields. |
| `V11__cicd_lifecycle_hardening.sql` | 0 | Empty, zero bytes and already applied. No DDL or data changes. |
| `V12__allow_pending_provider_execution_identity.sql` | -836279990 | Relaxes `ci_builds.provider_execution_id` so a pending execution can lack an ID. |
| `V13__cicd_correlation_and_recovery.sql` | -2104607209 | Backfills a required unique build correlation UUID. Adds legacy approval reservation and idempotency fields. |
| `V14__align_cicd_entity_schema.sql` | -1015196457 | Extends legacy repositories, deployments, rollback history, webhook events and approvals. The new UUID references here have no new foreign-key declarations. |
| `V15__milestone3_cicd_devops_platform.sql` | -913652380 | Creates the separate current entity model. No legacy rename, drop, data copy, PAT conversion or approval migration. |

**Preserve the entire sequence.** An earlier local Git snapshot (`874cbc5`) already contains the empty V11 blob. The reason for its original emptiness remains unknown. Its filename cannot establish which changes were intended. Replacing or removing it would change the resolved history. V15 can coexist with V9–V14 by using distinct table names. Coexistence does not make the data interchangeable.

## How Spring divides the work

| Package | Responsibility and handoff |
|---|---|
| `api` | Three authenticated controllers resolve requests and return `CicdModels` projections or dashboard data. `CicdWebhookController` accepts provider-specific raw bodies separately. |
| `config` and `security` | `CicdProperties` supplies settings. `CicdAccessService` checks the actor and project. Encryption, destination validation and webhook routing are described in [security and setup](M3_SECURITY_AND_SETUP.md). |
| `service` | `ProviderConnectionService`, `PipelineService`, `BuildExecutionService` and `DeploymentAndReleaseService` own operations and transactions. Webhook and scheduler paths reuse execution logic. `CicdDashboardService` aggregates stored outcomes. |
| `integration` | GitHub installation and repository logic lives next to the GitHub client. Jenkins is a client called by execution services. SonarQube and registry services own evidence collection. |
| `domain` and `repository` | Nineteen JPA entities plus `CicdEnums`. Spring Data repositories implement lookups, locking and aggregate queries. `ContainerImageRepositoryRepository` stores repository associations and `ContainerImageRepositoryJpa` stores individual images. |

`CicdAuditService.record` writes the shared audit log with actor, action, target, metadata and a fresh audit correlation ID. A build attempt UUID can appear in the metadata. Audit ID, API request ID and execution correlation UUID serve different purposes.

## Following a row through V15

This diagram shows selected foreign keys. A circle at the parent end means the reference is optional. The [schema reference](M3_SCHEMA_REFERENCE.md) includes the remaining user, project and provider links.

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

Across the 19 entities, 281 field and join-column names correspond to V15 columns by annotation or conventional snake case. This static comparison does not verify types at runtime. For example, `CicdBuildAttempt.build` maps to `build_id` and `correlationUuid` maps to `correlation_uuid`. Configuration schemas, input maps and webhook payloads use JSONB. Execution times use `TIMESTAMP` in V15, whereas legacy tables use `TIMESTAMPTZ`. GitHub discovery interprets the local creation time in the JVM’s default zone before deriving an instant.

## From a project to an execution

1. `GitHubIntegrationService.registerRepository` records the project, responsible employee, registering actor, PM owner, optional supervisor and contributors. The GitHub repository identifier is a string. V15 makes `(provider_type, external_repo_id)` globally unique. The internal primary key is `id`.
2. `PipelineService.create` requires an active repository in the project. Optional SonarQube and image repository references must belong to that project. Jenkins requires an active Jenkins connection. GitHub execution uses the repository’s installation connection.
3. Creation writes revision 1, disabled and `PENDING_APPROVAL`. Editing increments the revision, disables execution and returns it to pending approval. `saveRevision` copies branch, workflow/job, folder, input schema, defaults, quality policy and change information. It omits the optional artifact and analysis association IDs. An administrator approves the configuration and latest revision and can enable it immediately.
4. `BuildExecutionService.triggerBuild` checks active project access, operating role, enabled approval and active repository. Supplied inputs override defaults. Only the configured `required` list is checked for missing or blank values. A nonblank override replaces the configured branch. The new logical build gets the next number within the pipeline.
5. `createAndPersistAttempt` assigns an attempt number, UUID, execution provider and input parameters. It calls `saveAndFlush` before dispatch and sets the parent’s `latestAttemptId`. The provider call still occurs inside the surrounding transaction. A flush is not an independent commit. An outward call and a database commit can have different outcomes.

### What constitutes a new attempt?

`rerunBuild` locks the parent via `findByIdForUpdate`, checks operating authority and approved enablement, and rejects an active latest attempt or unresolved dispatch. It keeps the branch, reuses prior input parameters and creates a fresh UUID under the same build. It dispatches again using the pipeline entity. There is no attempt-to-revision foreign key, immutable workflow snapshot or second call to the trigger path’s required-input merge. Historical reconciliation also reads the linked configuration.

| Identity or field | Meaning and enforcement |
|---|---|
| `cicd_builds.id` / `build_number` | Global row key and per-pipeline number. A unique pair protects the latter. Concurrent max-plus-one allocations can conflict. |
| `latest_attempt_id` | Nullable scalar maintained by the service. V15 declares no FK or same-parent check. `syncParentBuildStatus` updates the parent for a matching or absent pointer. Cancellation writes the parent directly. |
| `build_id, attempt_number` / `correlation_uuid` | Unique pair and separately unique string. The service generates a UUID. SQL does not validate the UUID format. |
| `github_run_id` / `github_run_attempt` | Nullable external run and provider retry number. `github_run_id` has a non-unique index. The service checks existing claims and locks the unchanged local attempt. |
| `jenkins_queue_id` / `jenkins_build_number` | Nullable queue and job execution references. The queue index is non-unique. The job comes from the pipeline. |
| `dispatch_status` / `status` | Acceptance and execution are independent. Allowed values are checked separately. The database permits combinations the service would normally avoid. |
| `started_at`, `completed_at`, `duration_seconds` | Local timestamps and elapsed seconds. Dispatch can set start time before provider execution. |
| `recovered_by`, `recovered_at`, `failure_reason`, `last_reconciled_at` | Recovery attribution, operator note or error and reconciliation timestamp. A timestamp alone cannot establish a provider result. |

## Polling, fetch strategy and dashboard reads

`NexusApplication` enables scheduling. `CicdReconciliationScheduler` selects IDs in `QUEUED`, `IN_PROGRESS` or `OUTCOME_UNKNOWN`, ordered by ID and processes each separately. One failure is logged by exception class and does not stop later attempts. The fixed delay defaults to 30 seconds after a pass.

`CicdBuildAttemptRepository.findReconciliationTarget` projects project and provider. The GitHub fetch graph follows the repository, installation and connection. Jenkins loads the pipeline connection. `PipelineConfiguration` leaves optional SonarQube and image associations lazy. These choices limit the joins implicated in the earlier PostgreSQL target-list failure. Attempt responses are mapped to DTOs within service transactions. See `CicdFetchPlanTest` and `CicdReconciliationSchedulerTest` for the corresponding coverage.

`CicdDashboardService.getProjectDashboard` groups **logical builds** by status and provider. Success percentage divides successful builds by all builds. Active executions combine queued and in-progress rows, with unknown outcomes separate. `averageLatestDuration` joins through the latest attempt pointer and averages non-null durations. Empty averages and empty success rates yield zero. Quality counts summarize analysis rows, deployment counts group by environment, and image, release and rollback totals count persisted records.

## Where enforcement ends

- V15 declares 74 foreign keys, 30 value checks, 27 explicit indexes and 11 timestamp triggers. No trigger dispatches a provider job, validates a digest, advances a lifecycle or synchronizes a parent build.
- `CicdEnums.DiscoveryMode` contains three values. V15 accepts `AUTOMATIC` and `MANUAL_FALLBACK` on pipelines, but `AUTOMATIC` and `MANUAL_VERIFIED` on SonarQube and registry associations. A shared enum does not guarantee a valid insert.
- `pipeline_revisions(pipeline_id, revision_number)` and `sonarqube_analyses.ce_task_id` lack uniqueness guarantees. The former has a non-unique index. A singular task lookup assumes a resolvable association.
- The legacy approval reservation columns do not protect `deployment_approvals`. V15 allows multiple approvals per deployment, optional image references and nullable expected digests. The [delivery lifecycle](M3_IMPLEMENTATION_OVERVIEW.md#delivery-decisions-and-outcomes) explains the consequences.
