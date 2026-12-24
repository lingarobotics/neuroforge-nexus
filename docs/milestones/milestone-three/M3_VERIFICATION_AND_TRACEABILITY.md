# M3 verification and traceability

**Review scope** — `feature/milestone-three-implementation` working tree at local HEAD `c78b3ea`, 24 December 2026. The working tree includes untracked implementation, test and migration files. HEAD alone cannot reproduce this inventory. This review inspected source, SQL, configuration and existing evidence. It executed no tests, builds, migrations or provider calls.

## Reading a status

| Classification | Meaning |
|---|---|
| **IMPLEMENTED** | A source path implements the named, bounded capability. Runtime verification is a separate question. |
| **PARTIALLY IMPLEMENTED** | Some steps exist, but an identified requirement or handoff is missing. |
| **NOT IMPLEMENTED** | The reviewed path has no implementation for the specified operation. |
| **PLANNED** | Design work remains in the ADR’s proposed sequence. This label conveys no delivery date or approval. |
| **UNVERIFIED** | Evidence cannot establish an operational claim for this working tree or environment. |

## Evidence already available

| Evidence | Supported conclusion | Limits |
|---|---|---|
| Earlier frontend router run from `frontend/` using `npm.cmd test -- --watch=false --browsers=ChromeHeadless --progress=false --include=src/app/app.routes.spec.ts` | The original placement reproduced a failure with 7 passes and 1 failure. After the correction, all 8 passed. | Router harness with a simulated authenticated return and substituted API client. No live Keycloak exchange. |
| Earlier complete frontend run using `npm.cmd test -- --watch=false --browsers=ChromeHeadless --progress=false` | **54 passed**, exit 0. | Historical frontend result. It does not exercise live integrations. |
| Earlier GitHub Actions observation in the local debugging journey, image 17 under `docs/debugging/images/milestone-three-hibernate-and-cicd-integration-journey/` | Nexus displayed successful GitHub run `51438067464`, logical build 1, local build ID 10, attempt 4 and duration 60 seconds. The operator selected `main` in the UI. | One observed outcome. The screenshot is local evidence and may be absent from another checkout. It cannot certify a dedicated publication workflow, scanner results or a deployment. |
| Earlier read-only PostgreSQL history comparison | Both inspected databases recorded V9–V15 successfully with matching checksums, including empty V11. See the [migration table](M3_BACKEND_AND_DATABASE.md#migration-history). | No fresh installation, startup validation or current database inspection in this review. |
| Earlier documentation mentions backend unit/integration executions and a frontend production build | Historical claims retained for context. | **UNVERIFIED** against the current tree. No new run or matching full set of execution logs was established here. |

## Requirement-to-evidence matrix

Letters refer to the [original decisions](M3_ARCHITECTURE_DECISION_RECORD.md). The mentor guide cited there is absent from this directory. This matrix traces the recorded requirements and code without claiming an independent sign-off against an unavailable reference.

| Requirement | Classification | Implementation evidence | Remaining acceptance evidence |
|---|---|---|---|
| A · Registration authority and responsible employee | IMPLEMENTED | `CicdAccessService`, `GitHubIntegrationService.registerRepository`, `repository_integrations` and `repository_contributors` | Confirm project-specific role assignments in the intended tenant. |
| B · App installation and activation | PARTIALLY IMPLEMENTED | State lock, expiry, idempotent callback and administrator activation. [Angular return flow](M3_FRONTEND_OPERATIONS.md#github-app-return-through-login). | Remote metadata lookup is conditional. Verify real setup return, access scope and the intended session-binding policy. |
| C · Immutable repository identity | IMPLEMENTED | V15 `uq_repo_integration_ext` and lookup by external ID. | Registration accepts submitted snapshots. Verify rename, transfer and access-loss recovery. |
| D · Configuration, revision and validation | PARTIALLY IMPLEMENTED | `PipelineService`, `pipeline_revisions`, `mergeAndValidateParameters`. | Confirm workflow dispatch support, full parameter schema checks, rerun inputs and revision identity. |
| E · Logical builds and execution attempts | IMPLEMENTED | `cicd_builds`, `cicd_build_attempts`, rerun lock and unique attempt UUID. | Verify concurrent triggers and provider acceptance followed by a local transaction failure. |
| E · Recovery and replay handling | PARTIALLY IMPLEMENTED | `GitHubWorkflowRun`, `WebhookProcessingService`, `CicdReconciliationScheduler`. | Duplicate deliveries return before signature rechecking. Recovery can leave an uncertain dispatch. Validate parallel delivery and unresolved Jenkins cases. |
| E · Automatic stage and detailed test-result import | NOT IMPLEMENTED | Stage listing and `upsertStage` exist. No production caller was found. The general workflow uploads test reports to GitHub. | No importer from those reports to current M3 records was identified. |
| F · Credential storage | IMPLEMENTED | `CredentialEncryptionService` and `ProviderConnectionService`. | Confirm actual key provisioning, continuity and provider revocation procedures. |
| F · Outbound protection | PARTIALLY IMPLEMENTED | `OutboundConnectionGuard` validates before connecting and disables redirects. | Peer-address enforcement, flag semantics and private-network isolation remain open. |
| G · Approvals and release records | PARTIALLY IMPLEMENTED | `DeploymentAndReleaseService` creates pending approvals, applies role rules and records reported results. | Check expiry persistence, repeat verification, independent provider protection and the null-digest branch. |
| G/K · External deployment and rollback | NOT IMPLEMENTED | [Delivery lifecycle](M3_IMPLEMENTATION_OVERVIEW.md#delivery-decisions-and-outcomes) accepts caller evidence without an external executor. | Require a provider operation ID and independently observed target and restored digests for acceptance. |
| H · Jenkins | PARTIALLY IMPLEMENTED | `JenkinsApiClient`, queue polling, `Jenkinsfile` and a shared-secret webhook handler. | Live job discovery, cancellation, agent credentials, queue recovery and matching job evidence are UNVERIFIED. |
| I · SonarQube | PARTIALLY IMPLEMENTED | `SonarQubeService` records and refreshes supplied tasks. Blocking policy checks the latest analysis for an attempt. | Missing automatic CE task reporting. Demonstrate a task, gate and measures attributable to one execution. |
| J · Additive migrations | IMPLEMENTED | [Schema reference](M3_SCHEMA_REFERENCE.md) maps the legacy UUID tables and V15 entity tables. | Flyway validation and Hibernate startup against a freshly migrated database are UNVERIFIED. |
| K · OCI image evidence | PARTIALLY IMPLEMENTED | `ContainerRegistryClient`, `ContainerArtifactService` and conditional publishing definitions. | No automatic report of the published digest. Verify registry authentication, full digest identity and producing attempt. |
| Shared dashboard | PARTIALLY IMPLEMENTED | `CicdDashboardService` aggregates logical builds and latest durations. [Dashboard guide](M3_FRONTEND_OPERATIONS.md) maps six tabs. | Several client operations have no template controls. Verify project changes during slow or failed requests. |
| Cross-provider acceptance | PLANNED | ADR sections 5 and 7 describe the intended demonstration. | A complete chain from provider run through analysis, published image, deployment and restoration remains UNVERIFIED. |

## Where regression coverage lives

[Backend test package](../../../backend/src/test/java/com/neuroforge/nexus/cicd/) · [Frontend source and specs](../../../frontend/src/app/)

| Test source | What the assertions exercise |
|---|---|
| `CicdSecurityAndGuardTest` | Encryption and tampering, selected destination restrictions, HMAC and rejection of a mutable tag as a digest. |
| `CicdWorkflowIntegrationTest` | Local ownership and permissions, operator recovery, gate blocking, approval decisions, supplied matching and mismatching evidence, release and rollback state. The test constructs records and supplies results. |
| `GitHubInstallationCallbackTest` | Repeated and conflicting installation IDs, cancelled or expired requests, missing IDs and disconnect. |
| `RepositoryRegistrationValidationTest` | Employee eligibility and repository uniqueness across projects. |
| `P0StabilizationTest` | Rejected webhook persistence, unique or ambiguous discovery, bound runs, provider failures, unresolved reruns and invalid App keys. |
| `integration/github/GitHubApiClientTest` and `GitHubWorkflowRunTest` | Dispatch request, empty acceptance, filtered search, identity checks, stale updates and status mapping. |
| `service/BuildExecutionServiceDiagnosticTest` | Error extraction, bounded diagnostics and redaction examples. |
| `service/CicdFetchPlanTest` and `CicdReconciliationSchedulerTest` | ID polling, lazy associations, detached DTOs, mocked GitHub and Jenkins reconciliation, parent synchronization, dashboard aggregates and per-attempt failure isolation. |
| `app.routes.spec.ts`, `core/guards/auth.guard.spec.ts` and `features/authentication/login/login.component.spec.ts` | Callback preservation, ordinary navigation, restored login, five permitted roles and denial without one. |
| `features/cicd/cicd-dashboard/cicd-dashboard.component.spec.ts` and `core/services/cicd-api.service.spec.ts` | Callback handling, cancellation, duplicate suppression, uncertain dispatch, rerun protection, repository discovery and employee lookup. |

**Database coverage boundary.** The workflow, callback, stabilization and repository registration Spring tests use H2 in PostgreSQL mode with Flyway disabled and Hibernate create-drop. The fetch-plan JPA test can use H2 or a PostgreSQL test container and also disables Flyway in favour of create-drop. They cannot demonstrate that V9–V15 migrate successfully or that the application validates the resulting schema.

## Evidence needed for a full demonstration

For one authorized execution, retain the project, pipeline revision, logical build, attempt number, UUID and provider ID. Tie the scanner task and gate to that execution, then identify the registry repository and immutable digest. Record independent approval and provider protection evidence, deployment execution, observed target digest and rollback observation. Keep secrets, callback state and raw authorization headers out of shared evidence. A dashboard status alone cannot close these checks.
