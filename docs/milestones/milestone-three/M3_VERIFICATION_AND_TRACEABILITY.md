

# M3 verification and traceability

**Review scope:** `feature/milestone-three-implementation` at local HEAD `00c2d13633b783b92685a4fe41c06ba5f25e7779`.

Existing M3 documentation changes remain in the working tree. This document update is documentation-only. Source code and migration behavior were cross-checked against the current working tree.

No tests, builds, migrations, database connections, provider calls, or service restarts were performed as part of this documentation review.

## Reading a status

| Classification | Meaning |
|---|---|
| **IMPLEMENTED** | A source path implements the named, bounded capability. Runtime verification is a separate question. |
| **IMPLEMENTED at source level** | The source flow is present and reviewable. This classification makes no claim about a live provider or environment. |
| **PARTIALLY IMPLEMENTED** | Some steps exist, but an identified requirement or handoff is missing. |
| **NOT IMPLEMENTED** | The reviewed path has no implementation for the specified operation. |
| **PLANNED** | Design work remains in the ADR's proposed sequence. This label conveys neither a delivery date nor approval. |
| **UNVERIFIED** | Available evidence cannot establish an operational claim for this working tree or environment. |

A source-level classification must not be read as proof of successful provider execution, database persistence, or independently observed outcomes.

## Evidence already available

| Evidence | Supported conclusion | Limits |
|---|---|---|
| Earlier frontend router run from `frontend/` using `npm.cmd test -- --watch=false --browsers=ChromeHeadless --progress=false --include=src/app/app.routes.spec.ts` | The original placement reproduced a failure with 7 passes and 1 failure. After correction, all 8 tests passed. | Router harness with a simulated authenticated return and substituted API client. No live Keycloak exchange. |
| Earlier complete frontend run using `npm.cmd test -- --watch=false --browsers=ChromeHeadless --progress=false` | **54 passed**, exit code 0. | Historical frontend result. It does not exercise live integrations. |
| Earlier GitHub Actions observation in the local debugging journey, image 17 under `docs/debugging/images/milestone-three-hibernate-and-cicd-integration-journey/` | Nexus displayed successful GitHub run `51438067464`, logical build 1, local build ID 10, attempt 4, and duration 60 seconds. The operator selected `main` in the UI. | One observed outcome. The screenshot is local evidence and may be absent from another checkout. It does not certify a dedicated publication workflow, scanner results, or a deployment. |
| Earlier read-only PostgreSQL migration-history comparison | Both inspected databases recorded V9–V15 successfully with matching checksums, including empty V11. See the [migration history](M3_BACKEND_AND_DATABASE.md#migration-history). | No fresh installation, startup validation, or current database inspection was performed in this review. |
| M3 audit report dated 30 December 2026, inspection baseline `96c550323fccbfd1431adb3492b38757cac113c5` | Reports 42/42 targeted backend tests; full backend verification with 193 passed and 3 skipped; 19/19 Docker Gateway tests; Angular production build success; and a separate persistence run with 176 passed and 3 skipped. | Reported results, not rerun for HEAD `00c2d13`. PostgreSQL Testcontainers were disabled for the full backend and persistence runs. |
| M3 audit report, local environment section | Reports Windows gateway mTLS connectivity, Engine registration, health checks, read-only inventory, and local OCI repository, tag, manifest, and association checks. | Historical live-environment evidence at the audit baseline. Not reverified for the current checkout or environment. |
| This documentation review | Source and migration behavior were cross-checked against the current working tree. | No tests, builds, database migrations, database inspection, provider calls, or service restarts were performed. |

## Requirement-to-evidence matrix

Letters refer to the [original architecture decisions](M3_ARCHITECTURE_DECISION_RECORD.md). The mentor guide cited there is absent from this directory. This matrix traces the recorded requirements and implementation paths without claiming an independent sign-off against an unavailable reference.

| Requirement | Classification | Implementation evidence | Remaining acceptance evidence |
|---|---|---|---|
| A · Registration authority and responsible employee | **IMPLEMENTED** | `CicdAccessService`, `GitHubIntegrationService.registerRepository`, `repository_integrations`, and `repository_contributors`. | Confirm project-specific role assignments in the intended tenant. |
| B · App installation and activation | **PARTIALLY IMPLEMENTED** | State lock, expiry, idempotent callback, and administrator activation. See the [Angular return flow](M3_FRONTEND_OPERATIONS.md#github-app-return-through-login). | Remote metadata lookup is conditional. Verify real setup return, access scope, and the intended session-binding policy. |
| C · Immutable repository identity | **IMPLEMENTED** | V15 `uq_repo_integration_ext` and lookup by external ID. | Registration accepts submitted snapshots. Verify rename, transfer, and access-loss recovery. |
| D · Configuration, revision, and validation | **PARTIALLY IMPLEMENTED** | `PipelineService`, `pipeline_revisions`, and `mergeAndValidateParameters`. | Confirm workflow dispatch support, complete parameter-schema checks, rerun inputs, and revision identity. |
| E · Logical builds and execution attempts | **IMPLEMENTED** | `cicd_builds`, `cicd_build_attempts`, rerun lock, and unique attempt UUID. | Verify concurrent triggers and provider acceptance followed by a local transaction failure. |
| E · Recovery and replay handling | **PARTIALLY IMPLEMENTED** | `GitHubWorkflowRun`, `WebhookProcessingService`, and `CicdReconciliationScheduler`. | Duplicate deliveries return before signature rechecking. Recovery can leave an uncertain dispatch. Validate parallel delivery and unresolved Jenkins cases. |
| E · Automatic stage and detailed test-result import | **NOT IMPLEMENTED** | Stage listing and `upsertStage` exist, but no production caller was found. The general workflow uploads test reports to GitHub. | No importer from those reports into current M3 records was identified. |
| F · Credential storage | **IMPLEMENTED** | `CredentialEncryptionService` and `ProviderConnectionService`. | Confirm actual key provisioning, continuity, and provider-revocation procedures. |
| F · Outbound protection | **PARTIALLY IMPLEMENTED** | `OutboundConnectionGuard` validates before connecting and disables redirects. | Peer-address enforcement, flag semantics, and private-network isolation remain open. |
| G · Approvals and release records | **PARTIALLY IMPLEMENTED** | `DeploymentAndReleaseService` creates pending approvals, applies role rules, and records reported results. | Check expiry persistence, repeat verification, independent provider protection, and the null-digest branch. |
| G/K · External deployment and rollback | **NOT IMPLEMENTED** | The [delivery lifecycle](M3_IMPLEMENTATION_OVERVIEW.md#delivery-decisions-and-outcomes) accepts caller evidence without an external executor. | Require a provider operation ID and independently observed target and restored digests for acceptance. |
| H · Jenkins | **PARTIALLY IMPLEMENTED** | `JenkinsApiClient`, queue polling, `Jenkinsfile`, and a shared-secret webhook handler. | Live job discovery, cancellation, agent credentials, queue recovery, and matching job evidence remain **UNVERIFIED**. |
| I · SonarQube | **IMPLEMENTED at source level** | `CodeAnalysisService` restricts standalone runs to an approved analysis-only pipeline. `EvidenceReconciler` reads the Jenkins artifact's task identity, binds it to the configured SonarQube server, polls Compute Engine, and records the completed analysis. | A live run, task, gate, and report attributable to one execution remain **UNVERIFIED** for the current checkout. |
| J · Additive migrations | **IMPLEMENTED** | The [schema reference](M3_SCHEMA_REFERENCE.md) maps the legacy UUID tables and current V15–V21 entity tables. | Flyway validation and Hibernate startup against a freshly migrated database remain **UNVERIFIED**. |
| K · OCI publication evidence | **IMPLEMENTED at source level** | `EvidenceReconciler` reads the reported digest, verifies the registry manifest, and links the verified publication to the build attempt. | This is distinct from image-push execution. A live automated publication, full digest identity, and producing attempt remain **UNVERIFIED**. |
| Shared dashboard and M3 workspaces | **PARTIALLY IMPLEMENTED** | `CicdDashboardService` aggregates logical builds. The frontend has `/cicd`, `/code-analysis`, and `/containers` workspaces. | The workspaces expose only part of the API surface. See the [frontend guide](M3_FRONTEND_OPERATIONS.md). Verify role-specific actions and stale responses. |
| M · Docker Engine and Windows gateway | **IMPLEMENTED at source level** | Backend supports approved `REMOTE_TLS`. The separate Windows gateway restricts access to an mTLS-authenticated, read-only Docker API allowlist and sanitizes container inspection data. | The prior audit reports a live connection. Current-checkout gateway, certificate, and Engine behavior have not been reverified here. |
| M · Docker inventory and observability | **PARTIALLY IMPLEMENTED** | Inventory, metrics, lifecycle events, image provenance, and a scheduled collector are present. | Queue saturation, partial-scan reconciliation, and unprobed capabilities described below need resolution or explicit risk acceptance. |
| N · OCI registry inventory | **IMPLEMENTED at source level** | V21 tables and registry services support read-only repository, tag, manifest, and local-image reconciliation. | This does not prove image publication. Current database application and live inventory remain unverified here. |
| Cross-provider acceptance | **PLANNED** | ADR sections 5 and 7 describe the intended demonstration. | A complete chain from provider run through analysis, published image, deployment, and restoration remains **UNVERIFIED**. |

## Where regression coverage lives

[Backend test package](../../../backend/src/test/java/com/neuroforge/nexus/cicd/) · [Frontend source and specs](../../../frontend/src/app/)

| Test source | What the assertions exercise |
|---|---|
| `CicdSecurityAndGuardTest` | Encryption and tampering, selected destination restrictions, HMAC, and rejection of a mutable tag as a digest. |
| `CicdWorkflowIntegrationTest` | Local ownership and permissions, operator recovery, gate blocking, approval decisions, supplied matching and mismatching evidence, release, and rollback state. The test constructs records and supplies results. |
| `GitHubInstallationCallbackTest` | Repeated and conflicting installation IDs, cancelled or expired requests, missing IDs, and disconnect. |
| `RepositoryRegistrationValidationTest` | Employee eligibility and repository uniqueness across projects. |
| `P0StabilizationTest` | Rejected webhook persistence, unique or ambiguous discovery, bound runs, provider failures, unresolved reruns, and invalid App keys. |
| `integration/github/GitHubApiClientTest` and `GitHubWorkflowRunTest` | Dispatch request, empty acceptance, filtered search, identity checks, stale updates, and status mapping. |
| `service/BuildExecutionServiceDiagnosticTest` | Error extraction, bounded diagnostics, and redaction examples. |
| `service/CicdFetchPlanTest` and `CicdReconciliationSchedulerTest` | ID polling, lazy associations, detached DTOs, mocked GitHub and Jenkins reconciliation, parent synchronization, dashboard aggregates, and per-attempt failure isolation. |
| `DockerEngineApprovalTest`, `DockerEngineMtlsTest`, `DockerEngineReaderFactoryTest`, `DockerInventoryServiceTest`, and `DockerObservabilityTest` | Engine approval, TLS material, reader restrictions, inventory bounds, metrics, and lifecycle evidence. |
| `RegistryInventoryTest`, `RegistryTransportTest`, and `ExecutionEvidenceTest` | Registry transport and inventory behavior, plus build-attempt evidence validation. |
| `SonarReportServiceTest` and `SonarQubeCredentialRotationTest` | Report-origin and project-boundary checks, report section behavior, credential replacement, and authorization failure paths. |
| `gateway/NeuroForge.DockerGateway.Tests/GatewayPolicyTests.cs` | Read-only route allowlisting, bounded stats and events requests, denied operations, and inspection sanitization. |
| `app.routes.spec.ts`, `core/guards/auth.guard.spec.ts`, and `features/authentication/login/login.component.spec.ts` | Callback preservation, ordinary navigation, restored login, five permitted roles, and denial without one. |
| `features/cicd/cicd-dashboard/cicd-dashboard.component.spec.ts` and `core/services/cicd-api.service.spec.ts` | Callback handling, cancellation, duplicate suppression, uncertain dispatch, rerun protection, repository discovery, and employee lookup. |
| `features/containers/registry-inventory.component.spec.ts` and `features/cicd/integration.spec.ts` | Registry inventory interaction and integrated container/CICD interface behavior. |

### Database coverage boundary

The workflow, callback, stabilization, and repository-registration Spring tests use H2 in PostgreSQL mode with Flyway disabled and Hibernate `create-drop`.

The fetch-plan JPA test can use H2 or a PostgreSQL test container. It also disables Flyway in favour of `create-drop`.

These tests cannot demonstrate that V9–V21 migrate successfully or that the application validates the resulting schema. The earlier PostgreSQL migration-history comparison covered V9–V15 only. Application of V16–V21 to any current database remains **UNVERIFIED**.

## Current-source cross-check and unresolved risks

### Docker scheduler and coordination

The earlier audit report describes queue-rejection recovery as implemented. The current [Docker collection scheduler](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerCollectionScheduler.java) configures `ThreadPoolExecutor.DiscardPolicy`.

When the executor queue is full, a submitted task can be silently discarded without throwing `RejectedExecutionException`. Consequently, the rejection handler does not clear that Engine's in-flight entry.

The scheduler uses an in-memory guard. The persisted `docker_collection_leases` model is not used for this coordination path. Multi-instance coordination is therefore not established.

### Collection completeness and reconciliation

Collection status and reconciliation authority are not identical:

- The container list is capped at 2,000. At that cap, the run is marked incomplete and container-removal reconciliation is skipped.
- The 2,000-container limit is applied after the full Docker API response has been materialized. The request does not ask the daemon to limit its response.
- The image list is also unbounded in the current client, and each listed image is inspected separately.
- Events span 60 seconds. A 256-event batch is treated as potentially truncated.
- Statistics are requested for at most 100 running containers.
- A partial run caused by truncated events or a failed image inspection still persists the containers and images that were observed.
- Image-removal reconciliation runs even when the overall collection is partial. Therefore, the earlier audit's broader statement that partial collections retain the previous inventory is not accurate for every partial cause.
- `DockerEngineCapabilities.defaultForApi` reports every capability as `SUPPORTED` without probing it.
- The reader has a disk-usage method, but the collection cycle does not call it.
- Lifecycle actions longer than 64 characters are normalized to `other`. V20's `TEXT` column does not mean long raw action strings are retained.

These findings distinguish the behavior of individual collection paths from the overall run status. In particular, a partial run does not guarantee that every category of prior inventory remains untouched.

### Frontend and authorization boundary

The Docker UI is Administrator-only for Engine and registry administration.

Project artifact controls also render for Project Managers and DevOps Engineers. The backend remains authoritative for authorization; a visible control does not establish that the specific operation is permitted.

The [frontend guide](M3_FRONTEND_OPERATIONS.md) records the route and UI boundaries.

### Review scope

These are source-review findings, not test failures observed during this documentation task. Application code was outside the requested change scope and was not modified.

## Evidence needed for a full demonstration

For one authorized execution, retain enough evidence to correlate each stage:

1. **Execution identity:** project, pipeline revision, logical build, attempt number, attempt UUID, and provider execution ID.
2. **Analysis evidence:** scanner task identity and quality-gate result bound to that execution.
3. **Publication evidence:** registry repository and immutable image digest, attributable to the producing attempt.
4. **Approval evidence:** independent approval and provider-side protection evidence.
5. **Deployment evidence:** deployment execution identity and independently observed target digest.
6. **Restoration evidence:** rollback execution and independently observed restored digest.

Keep secrets, callback state, and raw authorization headers out of shared evidence.

A dashboard status alone cannot close these checks. Before treating historical audit results as current release evidence, rerun the targeted suites, Flyway and Hibernate validation, and intended live checks against the current checkout.

