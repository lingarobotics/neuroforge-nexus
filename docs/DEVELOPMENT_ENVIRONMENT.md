

# NeuroForge Nexus: Development Environment

## 1. Purpose

This document describes the local development environment for NeuroForge Nexus, including the existing application infrastructure and the Milestone 3 (M3) CI/CD and DevOps platform.

The development environment uses Docker Compose for infrastructure services while the Spring Boot backend and Angular frontend run directly on the host machine.

M3 extends the existing application. It does not introduce a separate authentication system, project database, or independent application runtime.

This document covers:

- Local infrastructure and application topology.
- Environment configuration and secrets.
- PostgreSQL database selection and Flyway migrations.
- Keycloak authentication and frontend callback routing.
- Backend and frontend startup.
- M3 provider configuration.
- Runtime verification boundaries.
- Testing and database verification.
- Safe shutdown and persistence.

## 2. Technology and runtime overview

| Component | Technology / version | Local responsibility |
|---|---|---|
| Backend | Java 25, Spring Boot 4.2.0 | REST APIs, business logic, persistence, and provider integrations |
| Frontend | Angular 20.3.35 | Application interface and M3 operations dashboard |
| Database | PostgreSQL 16 | Application and Keycloak persistence |
| Authentication | Keycloak 26.0.7 | Employee authentication and identity |
| Database migration | Flyway 12.11.0 | Ordered schema migration |
| ORM | Hibernate, Spring Boot managed | JPA persistence and entity mapping |
| Messaging | Kafka 3.9.0 | Existing M2 event infrastructure |
| Frontend testing | Karma / Jasmine | Component, service, guard, and router tests |
| Backend testing | JUnit | Backend unit and integration tests |
| Optional Docker Engine gateway | .NET 10 | Separate Windows-only, loopback HTTPS/mTLS gateway to Docker Desktop's named pipe |

The repository also contains Azure Functions and existing email infrastructure. These remain part of the wider application but are not direct dependencies of the current M3 build-reconciliation path.

## 3. Local runtime architecture

The local environment separates infrastructure services from the application processes.

### 3.1 Infrastructure services

Docker Compose provides the infrastructure required by the application:

- PostgreSQL 16.
- Keycloak 26.0.7.
- Keycloak bootstrap service.
- Kafka 3.9.0.
- Persistent database and messaging volumes.
- Shared Docker network.

The custom Keycloak image includes the existing Brevo email-provider extension.

### 3.2 Host-run application processes

| Application | Local port | Runtime |
|---|---:|---|
| Spring Boot backend | 8081 | Host machine |
| Angular development server | 4200 | Host machine |
| Keycloak | 8082 | Docker |
| PostgreSQL | 5433 | Docker |

The backend connects to PostgreSQL through the host-accessible database port. Angular communicates with the backend through its configured API base URL.

The frontend also uses the development proxy configuration for the Keycloak authentication path. This supports the local authentication flow without requiring the browser to communicate directly with every internal service address.

### 3.3 High-level topology

```text
                         Browser
                            |
                     Angular :4200
                            |
                 +----------+----------+
                 |                     |
             Backend API          /auth proxy
                 |                     |
          Spring Boot :8081       Keycloak :8082
                 |                     |
                 +----------+----------+
                            |
                       PostgreSQL
                         :5433
                            |
                    Docker persistence

                    Kafka : Docker network
```

The diagram represents the local development topology. It does not imply that every M3 provider integration is deployed or executed through Docker Compose.

On Windows, the optional [Docker Desktop gateway](../gateway/NeuroForge.DockerGateway/README.md) runs separately from Compose. It exposes a read-only Engine API over loopback HTTPS with mutual TLS and forwards approved requests to the Docker Desktop named pipe.

Starting the NeuroForge application stack does not start or configure this gateway.

## 4. Repository configuration files

The following files participate in the local environment.

| File | Responsibility |
|---|---|
| `docker-compose.yml` | Defines infrastructure services, ports, networks, and persistent volumes |
| `.env.example` | Documents the local environment configuration template |
| `.env` | Contains private local environment values |
| `backend/src/main/resources/application.yml` | Backend datasource, Flyway, Hibernate, security, and application configuration |
| `frontend/src/assets/config.json` | Frontend runtime API and Keycloak configuration |
| `frontend/src/proxy.conf.json` | Angular development proxy configuration |
| `keycloak/realm-config.json` | Keycloak realm and client configuration |
| `keycloak/bootstrap.sh` | Keycloak bootstrap and service-account configuration |
| `keycloak/init-keycloak-schema.sql` | Initializes the separate Keycloak database schema |
| `scripts/start-backend.ps1` | Validates local backend prerequisites and starts Spring Boot |
| `scripts/start-frontend.ps1` | Checks frontend dependencies and starts Angular |
| `scripts/bootstrap-initial-admin.ps1` | Existing administrator bootstrap workflow |

The actual values in `.env` and other private configuration files must remain local.

Do not copy private credentials, encryption keys, access tokens, or provider secrets into documentation, screenshots, Git commits, or issue reports.

## 5. Environment variables and secrets

### 5.1 Environment file

The repository provides `.env.example` as the configuration template.

The local `.env` file contains the values consumed by Docker Compose and the startup tooling. It must not be committed.

When a new developer configures the environment:

1. Review `.env.example`.
2. Create the local `.env` using the documented template.
3. Supply the required local infrastructure values.
4. Configure provider credentials only when the corresponding integration is being exercised.
5. Keep all private values outside tracked documentation and source files.

Do not assume that every Spring configuration property is automatically exposed as an entry in `.env.example`.

### 5.2 M3 credential encryption

M3 introduces a dedicated provider credential encryption configuration.

| Setting | Purpose | Requirement |
|---|---|---|
| `CICD_CREDENTIAL_ENCRYPTION_KEY` | Supplies the application key used by `CredentialEncryptionService` | Must be configured with a valid Base64-encoded 32-byte key |

The encryption service uses AES-256-GCM for provider credential encryption and decryption.

The key is validated when the service is constructed. Consequently, a valid encryption key is required for backend startup with the current implementation, even if a developer is not actively registering a provider.

Do not use a placeholder or an incorrectly sized key.

The encryption key must be treated as a secret. Never commit its actual value.

### 5.3 M3 provider configuration

M3 configuration is represented by:

`backend/src/main/java/com/neuroforge/nexus/cicd/config/CicdProperties.java`

The configuration class uses the Spring configuration prefix:

```text
cicd
```

The following properties are represented in the application configuration model:

| Configuration property | Consumer | Responsibility |
|---|---|---|
| `credentialEncryptionKey` | `CredentialEncryptionService` | Provider credential encryption |
| `githubApiBaseUrl` | `GitHubApiClient` | GitHub API destination |
| `githubWebBaseUrl` | `GitHubIntegrationService` | GitHub installation URL generation |
| `githubAppSlug` | `GitHubIntegrationService` | GitHub App installation navigation |
| `githubWebhookSecret` | `WebhookProcessingService` | Configured GitHub webhook verification fallback |
| `reconciliationPollIntervalMs` | Reconciliation scheduler | Provider reconciliation interval |
| `httpConnectTimeoutMs` | `OutboundConnectionGuard` | Outbound connection timeout |
| `httpReadTimeoutMs` | `OutboundConnectionGuard` | Outbound response timeout |
| `productionApprovalExpiryHours` | `DeploymentAndReleaseService` | Production approval expiration policy |
| `sonarAccounts` | SonarQube configuration consumers | Non-secret local SonarQube account metadata declared in `application.yml` |

The provider reconciliation interval defaults to 30 seconds.

The scheduler also resolves its interval through its scheduled property expression. The scheduler configuration and `CicdProperties` must remain consistent.

Docker observation has separate scheduled properties:

| Property | Default | Responsibility |
|---|---|---|
| `cicd.docker.collection-interval-ms` | `60000` | Docker collection interval |
| `cicd.docker.retention-cron` | `0 15 3 * * *` | Docker retention schedule |

These are scheduler expressions, not fields on `CicdProperties`.

Docker collection is disabled per Engine until an Administrator enables monitoring.

**Configuration documentation boundary:** The presence of a property in `CicdProperties` does not establish that a matching environment-variable entry is already present in `.env.example`. Before adding environment-variable names to this document or the template, verify the actual Spring property binding and application configuration.

### 5.4 Provider-specific credentials

The following integrations require their own provider configuration when used:

- GitHub App installation and authorization.
- GitHub webhook verification.
- Jenkins connection and authentication.
- SonarQube connection and project association.
- Container registry authentication and repository access.

These credentials are managed through the M3 provider connection functionality and the associated encrypted persistence model.

They should not be confused with the local infrastructure credentials used to start PostgreSQL or Keycloak.

## 6. PostgreSQL database and migration history

### 6.1 Database responsibility

PostgreSQL is the persistent storage layer for the existing application and M3.

The application and Keycloak use separate database schemas. Keycloak initialization is supported by:

`keycloak/init-keycloak-schema.sql`

The Spring Boot backend uses the application datasource configured in:

`backend/src/main/resources/application.yml`

The local database connection must point to the intended NeuroForge application database.

Before starting the backend, verify the selected database name and port. A successful PostgreSQL connection alone does not establish that the backend is connected to the intended database.

### 6.2 Flyway migration history

The repository contains the ordered migration history from V1 through V21.

| Migration range | Responsibility |
|---|---|
| V1–V8 | Existing application foundation and M1/M2 persistence |
| V9–V14 | Historical M3 schema generation and subsequent remediation |
| V15 | Core M3 CI/CD and DevOps entity model, 19 tables |
| V16–V21 | Standalone code analysis, Docker Engine and observability, provenance, and OCI registry inventory additions |

The migration files must remain in the repository and must not be removed merely because the current application uses the V15 entity model.

### 6.3 Historical M3 schema: V9–V14

The historical M3 migration sequence introduced the earlier CI/CD schema and subsequent lifecycle, correlation, and compatibility changes.

The historical schema contains 14 tables.

These migrations preserve the ordered database history and the earlier M3 database generation.

V11 is an empty migration that was successfully applied historically. Its empty content and checksum are part of the established migration history.

**V11 must remain unchanged.**

### 6.4 Current M3 schema: V15–V21

V15 introduced the core M3 entity model:

`V15__milestone3_cicd_devops_platform.sql`

V15 creates 19 tables, including:

- Provider connections and GitHub App installations.
- Repository integrations and contributors.
- Pipeline configurations and revisions.
- Logical builds and individual build attempts.
- Pipeline stages and webhook events.
- SonarQube project associations and analyses.
- Container image repositories and images.
- Environments, deployments, and approvals.
- Releases and rollbacks.

V16–V21 add 19 current entity-mapped tables without replacing the V15 model:

- **V16:** Adds standalone code-analysis runs and Docker Engine connections.
- **V17:** Adds publication and execution-evidence provenance.
- **V18:** Adds Docker transport, API negotiation, and monitoring metadata.
- **V19:** Adds Docker Engine incarnations, collection, inventory, metrics, lifecycle, and provenance tables.
- **V20:** Widens the Docker lifecycle action column to `TEXT`.
- **V21:** Adds five OCI registry inventory tables and registry connection metadata.

The source migration inventory therefore contains 52 M3 tables: 14 historical UUID tables from V9/V10 and 38 current entity-mapped tables from V15–V21.

This is a source inventory, not evidence that all versions have been applied to a particular database.

The distinction between historical and current schema generations is important:

```text
Existing application foundation
             |
           V1–V8
             |
     Historical M3 schema
          V9–V14
             |
       V15 core model
             |
       V16–V21 additions
             |
 38 current JPA-mapped tables
```

The historical M3 tables are not interchangeable with the current entity-mapped tables. Do not describe the current 38-table model as though it were created by V9 or by V15 alone.

### 6.5 Migration verification boundary

Previous database investigations reported matching V9–V15 checksums across the two inspected PostgreSQL databases.

The 24 December 2026 repository inventory also recorded that local migration checksums were consistent with those earlier results. The inventory itself did not connect to PostgreSQL or execute Flyway.

Those reports predate V16–V21. No database state for those later migrations is established by the earlier comparison.

The following are separate forms of evidence:

- Migration file presence in the repository.
- Local migration checksum calculation.
- Flyway history recorded in a database.
- Successful migration execution against a database.
- Hibernate entity compatibility with the resulting schema.

A test that disables Flyway and uses Hibernate `create-drop` does not independently verify the PostgreSQL migration sequence.

For database changes, verify the actual target database and migration history rather than relying only on application startup or H2-based tests.

## 7. Keycloak authentication

### 7.1 Authentication architecture

Keycloak provides authentication for NeuroForge Nexus.

The existing application security configuration validates JWTs and applies application-level authorization.

Relevant infrastructure includes:

- `keycloak/realm-config.json`
- `keycloak/bootstrap.sh`
- `frontend/src/assets/config.json`
- `frontend/src/proxy.conf.json`
- `frontend/src/app/core/auth/keycloak.service.ts`
- `backend/src/main/java/com/neuroforge/nexus/security/SecurityConfiguration.java`
- `backend/src/main/java/com/neuroforge/nexus/security/AccessService.java`

The frontend initializes Keycloak using runtime configuration. Authenticated API requests use the existing JWT interceptor.

### 7.2 M3 identity and authorization

M3 reuses the existing NeuroForge employee and project model.

The authenticated Keycloak subject is the identity used to resolve the application user. Email is a communication field and must not be treated as the immutable user identity.

M3 authorization also uses existing project ownership, project membership, and application roles.

The M3 access service applies operation-specific checks for provider registration, pipeline configuration, build execution, recovery, and deployment decisions.

### 7.3 GitHub App callback routing

The M3 GitHub App installation flow requires the browser to return to the application after GitHub authorization.

The Angular application includes callback-preservation logic in its authentication guard and login component.

The callback destination is preserved while authentication takes place and restored after successful login.

The `/cicd` route is protected by authentication and the existing M3 role restrictions.

The development proxy is therefore part of the local authentication flow, not merely a convenience for ordinary API requests.

The Angular callback-routing correction was covered by router regression tests. However, a complete live GitHub App, Keycloak, and backend authorization round trip was not performed during the reported M3 Hibernate verification.

## 8. Local startup procedure

Use the repository startup scripts and the existing Docker Compose configuration. Do not substitute guessed service names or configuration values.

### 8.1 Prerequisites

Before starting the environment, verify:

- Java 25 is installed and available to the terminal.
- Maven is available through the backend build configuration.
- Node.js and npm satisfy the frontend project requirements.
- Docker Desktop is running.
- Docker Compose is available.
- The local `.env` file exists and contains the required infrastructure configuration.
- The intended PostgreSQL database is available.
- The M3 credential encryption key is valid.

### 8.2 Start infrastructure

Start the Docker Compose infrastructure using the repository's Compose configuration.

Wait for PostgreSQL and Keycloak to become healthy and for the Keycloak bootstrap process to complete.

Do not start the backend while the required database or authentication infrastructure is still initializing.

### 8.3 Verify the database target

Before starting Spring Boot:

1. Confirm that PostgreSQL is reachable through the configured local port.
2. Confirm the intended application database name.
3. Confirm the application datasource configuration.
4. Check the Flyway migration history for that database.
5. Ensure the database contains the expected migration lineage.

This step is especially important when multiple NeuroForge databases or restored database copies exist locally.

### 8.4 Start the backend

Use:

`scripts/start-backend.ps1`

The script validates local backend prerequisites and starts the Spring Boot application through Maven, including the existing administrator bootstrap handling where applicable.

Verify that:

- Spring Boot starts successfully.
- The intended PostgreSQL database is used.
- Flyway completes without migration errors.
- Hibernate can validate the mapped schema.
- Keycloak authentication configuration is available.
- M3 configuration validation succeeds.

### 8.5 Start the frontend

Use:

`scripts/start-frontend.ps1`

The script checks frontend dependency availability and starts the Angular development server.

Open the local application through the configured frontend address:

`http://localhost:4200`

Verify that:

- The Angular application loads.
- Keycloak authentication works.
- The authenticated session is restored.
- The backend API is reachable.
- The application displays the expected navigation for the authenticated role.

### 8.6 Access the M3 workspaces

After authentication, M3 provides three routes:

- `/cicd` — pipeline, build, approval, and delivery operations.
- `/code-analysis` — independent SonarQube analysis runs, history, and reports.
- `/containers` — Docker Engine observations, OCI registry inventory, and project artifacts.

Each workspace uses the existing project API and backend authorization. Route guards and hidden controls are not authorization boundaries.

The CI/CD dashboard also loads supplementary quality, image, and deployment resources during project refresh. The environment-list operation can create default project environments when none exist. Consequently, refreshing `/cicd` may have a database side effect.

## 9. M3 provider integration configuration

### 9.1 GitHub App and GitHub Actions

The GitHub integration uses:

- GitHub App authorization.
- Installation identity and installation tokens.
- Repository registration.
- Immutable GitHub repository identity.
- Pipeline configuration.
- Workflow dispatch.
- Build-attempt correlation.
- Provider run discovery and reconciliation.

The GitHub workflow correlation UUID connects the NeuroForge build attempt to the provider execution.

The application distinguishes provider acceptance from confirmed execution identity and terminal execution status.

A successful dispatch response does not, by itself, establish that the workflow has completed successfully.

The demonstrated GitHub execution and reconciliation path is separate from simply having a workflow file in the repository.

### 9.2 Jenkins

The Jenkins integration provides application-side provider connectivity, job discovery, parameter handling, dispatch, and reconciliation.

The repository also contains a `Jenkinsfile` with backend testing and optional SonarQube and OCI publishing stages.

The Java integration being wired into the application does not establish that the repository Jenkinsfile has completed a live Jenkins execution.

### 9.3 SonarQube

The M3 implementation includes:

- SonarQube connection handling.
- Project associations.
- Analysis persistence.
- Compute Engine task lookup.
- Quality-gate evaluation.
- Quality metrics.

The standalone analysis flow requires an approved analysis-only pipeline that matches the selected project, source repository, SonarQube association, and branch.

`EvidenceReconciler` reads the Jenkins artifact's task identity, binds it to the configured SonarQube server, polls Compute Engine, and records the result.

The report's quality gate is read by analysis ID. Other report sections use current project data and may change after the analysis.

This source-level correlation does not itself prove a live analysis or a complete provider round trip.

See [SonarQube analysis reports](milestones/milestone-three/sonarqube/SONARQUBE_ANALYSIS_REPORTS.md).

### 9.4 Docker Engine and OCI registries

The backend Docker Engine reader supports approved `REMOTE_TLS` connections and negotiates a compatible API version from 1.43–1.47.

The optional Windows Docker Desktop gateway is a separate .NET process with loopback HTTPS/mTLS and a read-only API allowlist. It is not started by Docker Compose.

See the [gateway setup](../gateway/NeuroForge.DockerGateway/README.md) and [M3 Docker Engine verification](milestones/milestone-three/docker/engine/DOCKER_ENGINE_VERIFICATION.md).

Docker collection runs every 60 seconds by default when monitoring is enabled. Its current collection behavior has important limits:

- The container list is capped at 2,000, but the client materializes the full Docker API response before applying that local limit.
- Reaching the container cap makes the run incomplete and skips container-removal reconciliation.
- The image list has no equivalent explicit cap in the current client, and each listed image is inspected separately.
- Statistics are requested for at most 100 running containers.
- Events cover a 60-second window. A batch of 256 events is treated as potentially truncated.
- Partial runs can still persist observed containers and images. Image-removal reconciliation can run even when the overall collection is partial.
- The scheduler uses an in-memory overlap guard. Persisted Docker collection leases do not currently provide distributed coordination.
- The scheduler uses `ThreadPoolExecutor.DiscardPolicy`. Under queue saturation, a submitted task can be silently discarded without the rejection handler clearing the Engine's in-flight entry.
- Docker capability defaults are reported as `SUPPORTED` without probing each capability. The reader has a disk-usage method, but the collection cycle does not call it.
- Lifecycle actions longer than 64 characters are normalized to `other`. V20's `TEXT` column does not mean long raw action strings are retained.

These are source-level behavior and risk findings, not claims that every failure mode has occurred in the current environment.

Consult the [M3 verification guide](milestones/milestone-three/M3_VERIFICATION_AND_TRACEABILITY.md) for the requirement-to-evidence matrix and remaining acceptance checks.

Current OCI inventory is read-only. It discovers repositories, tags, and immutable manifests and can reconcile registry observations with local images.

This is separate from build-attempt publication evidence and the historical M3 publication workflow. Registry discovery does not prove that a CI execution published an image.

The backend can consume and verify a reported digest, but a live automated image-push and evidence chain remains a separate verification step.

See [OCI registry inventory](milestones/milestone-three/docker/registry/OCI_REGISTRY.md) and [historical M3 registry publication behavior](milestones/milestone-three/docker/registry/M3_REGISTRY_PUBLICATION.md).

The repository also contains a backend Dockerfile and separate OCI publishing definitions.

The backend Dockerfile is not consumed by the current local Compose topology. Its presence does not mean that the backend is automatically containerized during ordinary local development.

### 9.5 Deployment, releases, and rollbacks

The M3 deployment and release service models environment policies, approvals, deployment records, release decisions, and rollback records.

These domain operations should not be interpreted as proof of an external deployment or rollback execution.

When an intended digest exists, the service requires the reported deployment or restored digest to match it. A missing or mismatched digest leaves the outcome unverified.

If there is no intended digest, the service can record a successful operation with `digestVerified = false`.

Neither branch performs an external deployment or rollback. Do not interpret a success record without a verified digest as digest verification.

## 10. Local versus external execution

The local development environment provides the application infrastructure and the ability to develop and test provider integrations.

The following distinctions must remain explicit:

| Capability | What local configuration establishes | What requires separate verification |
|---|---|---|
| GitHub App | Application integration and configuration | Actual App installation and authorization |
| GitHub Actions | Workflow and dispatch integration | Successful provider execution and reconciliation |
| Jenkins | Java client and pipeline definition | Live Jenkins execution |
| SonarQube | Approved analysis-only pipeline, task correlation, and report support in source | Live run and report attribution in the current environment |
| Docker Engine | Approved remote TLS reader and optional Windows mTLS gateway | Current environment's live connection and collection behavior |
| OCI registry inventory | Read-only repository, tag, manifest, and local-image discovery | Current environment's live inventory and data freshness |
| OCI publication | Build-attempt evidence and manifest verification path | Live pipeline image push and reported-digest reconciliation |
| Deployment | Environment, approval, and deployment records | Actual external deployment |
| Rollback | Rollback records and verification logic | Actual restoration and verified target digest |

Do not describe a provider capability as operationally verified solely because its Java client, configuration class, workflow definition, or database entity exists.

## 11. Testing and verification

### 11.1 Backend tests

The backend uses JUnit tests for the existing application and M3.

M3 test coverage includes:

- Credential encryption and outbound URL restrictions.
- Webhook signature validation.
- GitHub installation callback handling.
- Repository registration validation.
- Build-attempt correlation.
- Provider run discovery.
- Reconciliation and recovery.
- Hibernate fetch-plan behavior.
- Dashboard aggregation.
- Scheduler failure isolation.
- Standalone SonarQube task, report, and credential handling.
- Docker Engine approval, TLS, inventory, metrics, and lifecycle behavior.
- OCI registry transport, inventory, and publication-evidence validation.
- Windows Docker Gateway request allowlisting and sensitive-configuration sanitization.

Several M3 Spring-based integration tests disable Flyway and use Hibernate-generated schemas with `create-drop`.

These tests provide application-level verification but do not independently establish the correctness of the complete PostgreSQL migration history.

The Codex implementation report dated 24 December 2026 recorded the following results for the Hibernate fetch-plan correction:

| Verification | Reported result |
|---|---|
| Focused M3 tests | 26/26 passed |
| Complete backend suite | 99 passed, 1 failed |
| Maven packaging | Successful |
| PostgreSQL-backed fetch-plan tests | Passed |
| Live backend restart | Not performed |

The single complete-suite failure was:

`SprintAndTaskWorkflowTest.dashboardCalculatesMetricsSafelyForEmptyAndPopulatedSprints`

The reported assertion was:

```text
expected: <5> but was: <0>
```

Codex reported reproducing the identical failure against the unmodified pre-change source. M2 remained outside the scope of the M3 correction.

These are historical verification results, not a claim that the tests were executed during every subsequent environment audit.

### 11.2 Frontend tests

The Angular project uses Karma and Jasmine.

Relevant M3 coverage includes:

- Dashboard behavior.
- API service requests.
- Authentication guard behavior.
- GitHub callback preservation.
- Login destination restoration.
- Application route authorization.

The 24 December 2026 audit recorded previously observed results of 54 passing frontend tests and no failures.

The authentication callback and router regression tests were separately recorded as 8/8 passing.

These results were historical verification results. The frontend suite was not rerun as part of the M3 Hibernate fetch-plan correction, and no frontend changes were required for that correction.

### 11.3 Database and Hibernate verification

The M3 Hibernate fetch-plan investigation was tested using PostgreSQL 16.16 and Hibernate 7.4.15.Final.

The original oversized SELECT was reproduced against PostgreSQL, and the corrected provider-specific fetch plans were verified through isolated PostgreSQL-backed tests.

The reported SQL measurements were:

| Operation | SELECT expressions |
|---|---:|
| Original attempt lookup | 2,358 |
| PostgreSQL limit | 1,664 |
| Corrected ordinary attempt lookup | 898 |
| GitHub reconciliation | 147 |
| Jenkins reconciliation | 113 |
| Reconciliation routing | 2 |
| Scheduler ID retrieval | 1 |
| Dashboard duration aggregate | 1 |

Detailed implementation findings, SQL measurements, and the HTTP 404 investigation are preserved in the [M3 Codex implementation and verification report](milestones/milestone-three/M3_CODEX_IMPLEMENTATION_AND_VERIFICATION_REPORT.md).

Database verification should distinguish:

1. Migration checksum consistency.
2. Successful Flyway migration execution.
3. Actual PostgreSQL schema structure.
4. JPA mapping compatibility.
5. Runtime application behavior.

H2-based integration tests must not be presented as PostgreSQL migration verification.

### 11.4 Provider verification

A provider integration should be described as verified only when the corresponding provider interaction and its resulting NeuroForge state have been observed.

For GitHub Actions, this includes successful dispatch, provider run identity resolution, reconciliation, persisted execution status, and corresponding dashboard presentation.

For Jenkins, SonarQube, OCI publishing, deployment, and rollback, the equivalent provider-specific evidence must be recorded separately.

The Codex M3 reconciliation tests used mocked GitHub and Jenkins provider APIs. They establish tested application behavior, not live external provider execution.

### 11.5 Runtime verification boundary

The corrected Hibernate implementation was tested and packaged in an isolated working copy.

The existing backend process was deliberately left running. Therefore, the reported successful test and packaging results do not establish that the corrected source was deployed to the running application.

The outstanding operational steps include:

1. Review the complete implementation diff.
2. Verify the active Spring profile of the existing Windows process.
3. Restart the backend using the corrected source after authorization.
4. Verify the authenticated M3 dashboard response.
5. Verify persisted database state.
6. Investigate the existing queued attempt without causing duplicate provider execution.
7. Verify real GitHub Actions and Jenkins provider responses.

No live reconciliation request, provider dispatch, deployment, rollback, database migration, or service restart was reported during the Codex verification session.

### 11.6 Later M3 audit evidence

The [M3 audit report](milestones/milestone-three/M3_AUDIT_AND_FINALIZATION_REPORT.md) records additional results at inspection baseline `96c550323fccbfd1431adb3492b38757cac113c5`:

| Verification | Reported result | Boundary |
|---|---|---|
| Targeted backend suite | 42 passed, 0 failed, 0 errors, 0 skipped | Historical run; not rerun for the current checkout |
| Full backend `mvn -f backend/pom.xml verify "-Dm3.postgres=false"` | 193 passed, 0 failed, 0 errors, 3 skipped | PostgreSQL tests were disabled |
| Docker Gateway test project | 19 passed, 0 failed, 0 skipped | Historical run |
| Angular production build | Succeeded | Historical run; no current build executed |
| Separate Docker persistence investigation | 176 passed, 0 failed, 0 errors, 3 skipped | PostgreSQL Testcontainers were disabled |

That audit also reports live Windows gateway and Engine checks, plus local OCI registry checks. These are historical environment observations, not current-checkout verification.

The audit's queue-rejection recovery claim conflicts with the current scheduler's `DiscardPolicy`. The [M3 verification guide](milestones/milestone-three/M3_VERIFICATION_AND_TRACEABILITY.md) records the source-level discrepancy and its effect.

No tests, builds, Flyway commands, database inspection, provider requests, or service restarts were performed during the documentation update that revised the verification guide.

## 12. Safe shutdown and persistence

When stopping the local environment:

1. Stop the Angular development server.
2. Stop the Spring Boot backend.
3. Stop the Docker Compose services using the repository's normal shutdown procedure.
4. Preserve the configured PostgreSQL and Keycloak volumes.

Avoid commands that remove persistent volumes unless database destruction is explicitly intended.

The `.env` file and local provider credentials must remain protected.

Do not treat generated reports, IDE files, Maven output, or Angular caches as database backups.

A database backup must be created and verified independently before destructive database operations.

## 13. Configuration and maintenance boundaries

The following rules apply when changing the development environment:

- Preserve the existing V1–V8 migration history.
- Preserve the historical M3 V9–V14 migration sequence.
- Preserve the empty, successfully applied V11 migration.
- Preserve V15 as the migration introducing the core 19-table M3 model.
- Preserve the additive V16–V21 migrations. Do not describe the 38 current entity-mapped M3 tables as a single V15-only schema.
- Do not attribute the current M3 schema to V9 or treat the 14 legacy UUID tables as interchangeable with the current entity model.
- Do not introduce environment-variable names without verifying their actual binding.
- Do not expose private `.env` values in documentation or commits.
- Do not assume that every provider integration has been live-tested.
- Do not assume that the local Compose configuration starts the backend or frontend.
- Keep the local development topology distinct from deployment infrastructure.
- Keep M1/M2 troubleshooting history separate from M3 troubleshooting history.
- Distinguish Codex-generated implementation reports from independently verified runtime evidence.
- Preserve original investigation artifacts separately from the articulated engineering documentation.

## 14. Related documentation

| Document | Subject |
|---|---|
| [README](../README.md) | Project introduction and entry point |
| [Keycloak configuration](KEYCLOAK_CONFIGURATION.md) | Authentication and Keycloak configuration |
| [M3 architecture decision record](milestones/milestone-three/M3_ARCHITECTURE_DECISION_RECORD.md) | M3 architectural decisions and constraints |
| [M3 backend and database](milestones/milestone-three/M3_BACKEND_AND_DATABASE.md) | M3 backend structure and database design |
| [M3 implementation overview](milestones/milestone-three/M3_IMPLEMENTATION_OVERVIEW.md) | M3 implementation architecture and workflow |
| [M3 integrations and API](milestones/milestone-three/M3_INTEGRATIONS_AND_API.md) | Provider integrations and REST API contracts |
| [M3 security and setup](milestones/milestone-three/M3_SECURITY_AND_SETUP.md) | M3 security and provider setup |
| [M3 verification and traceability](milestones/milestone-three/M3_VERIFICATION_AND_TRACEABILITY.md) | Verification evidence and implementation traceability |
| [M3 Codex implementation and verification report](milestones/milestone-three/M3_CODEX_IMPLEMENTATION_AND_VERIFICATION_REPORT.md) | Historical M3 implementation investigation, PostgreSQL evidence, corrective changes, and reported verification |
| [M3 Docker Engine verification](milestones/milestone-three/docker/engine/DOCKER_ENGINE_VERIFICATION.md) | Windows gateway, Docker Engine setup, and verification |
| [M3 OCI registry inventory](milestones/milestone-three/docker/registry/OCI_REGISTRY.md) | Current read-only OCI inventory behavior |
| [M3 registry publication](milestones/milestone-three/docker/registry/M3_REGISTRY_PUBLICATION.md) | Historical M3 registry publication evidence |
| [Docker Gateway README](../gateway/NeuroForge.DockerGateway/README.md) | Separate Windows-only Docker Desktop gateway |
| [M3 Docker Compose troubleshooting](debugging/MILESTONE_THREE_DEBUGGING_DOCKER_COMPOSE_ENV_PARSING.md) | Docker Compose multiline environment-variable troubleshooting |
| [Database engineering standards](engineering-governance/DATABASE_ENGINEERING.md) | Database migration and engineering standards |
| [M1 debugging history](debugging/MILESTONE_ONE_DEBUGGING.md) | M1 debugging history |

---

**Document scope:** Local development environment and M3 configuration.

**Verification principle:** Configuration presence, source-code implementation, automated test results, database migration evidence, and live provider execution are distinct forms of engineering evidence. They must be documented separately.

---

## Author

Ramalingam Jayavelu  
Java Virtual Intern, Infosys Springboard

