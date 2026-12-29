# M3 integrations and REST API

Use this guide when implementing a client or investigating an integration. The [overview](M3_IMPLEMENTATION_OVERVIEW.md) follows the execution lifecycle. See [security and setup](M3_SECURITY_AND_SETUP.md) for identity and webhook processing and [the dashboard guide](M3_FRONTEND_OPERATIONS.md) for the controls exposed in Angular.

## REST conventions

The [controllers and CicdModels](../../../backend/src/main/java/com/neuroforge/nexus/cicd/api/) expose **61 method and path pairs** under `/api/v1/cicd`. Prefix every path below with that base. The first 58 use the normal JWT chain. The final three accept provider webhooks. **IMPLEMENTED** here means a handler exists. Its presence does not certify an external operation.

Success responses from the first three controllers carry `success`, `message`, `data`, `timestamp` and `requestId`. The result column gives HTTP status and the type of `data`. `object` denotes a map. Inputs are JSON record names unless marked as query arguments. A trailing `?` marks an optional argument. A value after `=` is the default. The trigger body itself is optional.

| Access code | Required scope |
|---|---|
| JWT | Authenticated by the main filter chain. This handler has no controller-level employee lookup. |
| U | JWT plus a mapped, non-terminated employee. |
| A | Administrator. |
| Initiate | Administrator, project manager or DevOps engineer. Installation initiation has no project argument. |
| Owner | Initiating employee or administrator, subject to callback state checks. |
| P | Employee with project access through administration, ownership or current membership. |
| Reg | Active project, P and administrator or project manager. |
| Ops | Active project, P and one of the three installation initiator roles. |
| Rec | Active project, P and administrator or DevOps engineer. |
| Decide | Active project, P and a different actor from the initiator. Production allows administrator or project manager. Other environments also allow DevOps. |

**Angular** indicates a method in [CicdApiService](../../../frontend/src/app/core/services/cicd-api.service.ts). A client method may have no visible dashboard control. The shared employee directory call is outside this route inventory.

### Connections, installations and repositories

`CicdConnectionController`

| Method and path | Input | Result | Access | Angular |
|---|---|---|---|---|
| `GET /connections` | Query `providerType?` | 200 `List<ProviderConnectionDto>` | JWT | Yes |
| `POST /connections` | `RegisterConnectionRequest` | 201 `ProviderConnectionDto` | A | Yes |
| `POST /connections/{connectionId}/approve` | Query `approvePrivateHost=false` | 200 `ProviderConnectionDto` | A | Yes |
| `POST /connections/{connectionId}/rotate-secret` | `RotateConnectionSecretRequest` | 200 `ProviderConnectionDto` | A | Yes |
| `POST /connections/{connectionId}/revoke` | — | 200 `ProviderConnectionDto` | A | Yes |
| `POST /connections/{connectionId}/health-check` | — | 200 `ProviderConnectionDto` | U | Yes |
| `GET /github/installations` | — | 200 `List<GitHubInstallationDto>` | JWT | Yes |
| `POST /github/installations/initiate` | Query `connectionId` | 201 `object` | Initiate | Yes |
| `POST /github/installations/callback` | `GitHubCallbackRequest` | 200 `GitHubInstallationDto` | Owner | Yes |
| `POST /github/installations/{installationDbId}/approve` | — | 200 `GitHubInstallationDto` | A | Yes |
| `POST /github/installations/{installationDbId}/disconnect` | — | 200 `GitHubInstallationDto` | A | Yes |
| `GET /github/installations/{installationDbId}/repositories` | — | 200 `List<object>` | JWT | Yes |
| `GET /projects/{projectId}/repositories` | — | 200 `List<RepositoryIntegrationDto>` | P | Yes |
| `POST /projects/{projectId}/repositories` | `RegisterRepositoryRequest` | 201 `RepositoryIntegrationDto` | Reg | Yes |
| `POST /repositories/{repositoryId}/reconcile` | — | 200 `RepositoryIntegrationDto` | P | Yes |
| `GET /repositories/{repositoryId}/branches` | — | 200 `List<object>` | P | — |
| `GET /repositories/{repositoryId}/workflows` | — | 200 `List<object>` | P | — |
| `GET /jenkins/connections/{connectionId}/jobs` | — | 200 `List<object>` | JWT | — |
| `GET /jenkins/connections/{connectionId}/parameters` | Query `jobPath` | 200 `List<object>` | JWT | — |

### Pipelines, builds and dashboard

`CicdPipelineAndBuildController`

| Method and path | Input | Result | Access | Angular |
|---|---|---|---|---|
| `GET /projects/{projectId}/dashboard` | — | 200 `DashboardSummary` | P | Yes |
| `GET /projects/{projectId}/pipelines` | — | 200 `List<PipelineDto>` | P | Yes |
| `POST /projects/{projectId}/pipelines` | `CreatePipelineRequest` | 201 `PipelineDto` | Ops | Yes |
| `GET /pipelines/{pipelineId}` | — | 200 `PipelineDto` | P | — |
| `PATCH /pipelines/{pipelineId}` | `UpdatePipelineRequest` | 200 `PipelineDto` | Ops | — |
| `GET /pipelines/{pipelineId}/revisions` | — | 200 `List<PipelineRevisionDto>` | P | — |
| `POST /pipelines/{pipelineId}/approve` | Query `enableImmediately=true` | 200 `PipelineDto` | A | Yes |
| `POST /pipelines/{pipelineId}/enabled` | Query `enabled` | 200 `PipelineDto` | Ops | Yes |
| `GET /projects/{projectId}/builds` | — | 200 `List<BuildDto>` | P | Yes |
| `POST /pipelines/{pipelineId}/trigger` | `TriggerBuildRequest` (optional) | 201 `BuildAttemptDto` | Ops | Yes |
| `GET /builds/{buildId}/attempts` | — | 200 `List<BuildAttemptDto>` | P | Yes |
| `POST /builds/{buildId}/rerun` | — | 201 `BuildAttemptDto` | Ops | Yes |
| `GET /attempts/{attemptId}/stages` | — | 200 `List<PipelineStageDto>` | P | — |
| `POST /attempts/{attemptId}/cancel` | — | 200 `BuildAttemptDto` | Ops | Yes |
| `POST /attempts/{attemptId}/reconcile` | — | 200 `BuildAttemptDto` | P | Yes |
| `POST /attempts/{attemptId}/recover` | `RecoverAttemptRequest` | 200 `BuildAttemptDto` | Rec | Yes |

### Quality and container images

`CicdQualityAndArtifactController`

| Method and path | Input | Result | Access | Angular |
|---|---|---|---|---|
| `GET /sonarqube/connections/{connectionId}/projects` | — | 200 `List<object>` | U | — |
| `GET /projects/{projectId}/sonarqube/associations` | — | 200 `List<SonarAssociationDto>` | P | Yes |
| `POST /projects/{projectId}/sonarqube/associations` | `AssociateSonarProjectRequest` | 201 `SonarAssociationDto` | Ops | Yes |
| `GET /projects/{projectId}/sonarqube/analyses` | — | 200 `List<SonarAnalysisDto>` | P | Yes |
| `POST /sonarqube/analyses` | `RecordSonarAnalysisRequest` | 201 `SonarAnalysisDto` | P | — |
| `POST /sonarqube/analyses/{analysisId}/refresh` | — | 200 `SonarAnalysisDto` | P | Yes |
| `GET /docker/connections/{connectionId}/repositories` | — | 200 `List<String>` | U | — |
| `GET /projects/{projectId}/docker/repositories` | — | 200 `List<ContainerImageRepoDto>` | P | Yes |
| `POST /projects/{projectId}/docker/repositories` | `AssociateImageRepoRequest` | 201 `ContainerImageRepoDto` | Ops | Yes |
| `GET /projects/{projectId}/docker/images` | — | 200 `List<ContainerImageDto>` | P | Yes |
| `POST /docker/repositories/{imageRepositoryId}/discover` | — | 200 `List<ContainerImageDto>` | P | Yes |
| `POST /docker/repositories/{imageRepositoryId}/images` | `RecordPublishedImageRequest` | 201 `ContainerImageDto` | P | — |

### Environments, delivery and releases

`CicdQualityAndArtifactController`

| Method and path | Input | Result | Access | Angular |
|---|---|---|---|---|
| `GET /projects/{projectId}/environments` | — | 200 `List<EnvironmentDto>` | P | Yes |
| `PATCH /environments/{environmentId}` | `UpdateEnvironmentRequest` | 200 `EnvironmentDto` | Ops | — |
| `GET /projects/{projectId}/deployments` | — | 200 `List<DeploymentDto>` | P | Yes |
| `POST /deployments` | `InitiateDeploymentRequest` | 201 `DeploymentDto` | Ops | Yes |
| `GET /deployments/{deploymentId}/approvals` | — | 200 `List<DeploymentApprovalDto>` | P | — |
| `POST /deployments/{deploymentId}/approval-decision` | `DeploymentApprovalDecisionRequest` | 200 `DeploymentDto` | Decide | Yes |
| `POST /deployments/{deploymentId}/verify` | `VerifyDeploymentRequest` | 200 `object` | Ops | Yes |
| `GET /projects/{projectId}/releases` | — | 200 `List<ReleaseDto>` | P | Yes |
| `GET /projects/{projectId}/rollbacks` | — | 200 `List<RollbackDto>` | P | Yes |
| `POST /rollbacks` | `InitiateRollbackRequest` | 201 `RollbackDto` | Ops | Yes |
| `POST /rollbacks/{rollbackId}/verify` | `VerifyRollbackRequest` | 200 `RollbackDto` | Ops | Yes |

### Inbound webhooks

`CicdWebhookController` reads a raw JSON body and returns HTTP 200 with `deliveryId`, `status` and `note` when the service returns an event. See [webhook authentication](M3_SECURITY_AND_SETUP.md#webhook-authentication-and-replay) for duplicate and failure behaviour.

| Method and path | Delivery header | Additional headers |
|---|---|---|
| `POST /webhooks/github` | `X-GitHub-Delivery` | `X-GitHub-Event` and `X-Hub-Signature-256` |
| `POST /webhooks/jenkins` | `X-Jenkins-Delivery` | `X-NeuroForge-Webhook-Secret` |
| `POST /webhooks/sonarqube` | `X-SonarQube-Delivery` | `X-Sonar-Webhook-HMAC-SHA256` |

### JSON request fields

Fields in **bold** carry `@NotBlank` or `@NotNull` on validated requests. Service rules add conditions such as a Jenkins connection, positive installation ID, or matching project. Send decision and outcome booleans explicitly. Fields with no annotation may still be essential for a meaningful operation.

| Record | JSON fields |
|---|---|
| `RegisterConnectionRequest` | **`name`**, **`providerType`**, **`baseUrl`**, **`authType`**, `usernameOrAppId`, `secretCredential`, `webhookSecret`, `privateHost` |
| `RotateConnectionSecretRequest` | `secretCredential`, `webhookSecret` |
| `GitHubCallbackRequest` | **`stateToken`**, **`installationId`**, `setupAction` |
| `RegisterRepositoryRequest` | `githubInstallationId`, **`externalRepoId`**, **`ownerName`**, **`repoName`**, **`htmlUrl`**, `defaultBranch`, **`responsibleEmployeeUserId`**, `adminSupervisorUserId`, `contributorUserIds` |
| `CreatePipelineRequest` | **`repositoryIntegrationId`**, **`name`**, **`executionProvider`**, `providerConnectionId`, **`workflowOrJobIdentifier`**, `discoveryMode`, **`branch`**, `folderPath`, `inputSchema`, `defaultParameters`, `qualityGatePolicy`, `sonarqubeAssociationId`, `imageRepositoryId` |
| `UpdatePipelineRequest` | `branch`, `workflowOrJobIdentifier`, `folderPath`, `inputSchema`, `defaultParameters`, `qualityGatePolicy`, `sonarqubeAssociationId`, `imageRepositoryId`, `changeSummary` |
| `TriggerBuildRequest` | `branchOverride`, `inputParameters` |
| `RecoverAttemptRequest` | **`resolvedStatus`**, **`resolutionNote`** |
| `AssociateSonarProjectRequest` | **`connectionId`**, **`repositoryIntegrationId`**, **`sonarProjectKey`**, **`sonarProjectName`**, `discoveryMode` |
| `RecordSonarAnalysisRequest` | **`associationId`**, **`buildAttemptId`**, `ceTaskId` |
| `AssociateImageRepoRequest` | **`registryConnectionId`**, `repositoryIntegrationId`, **`imageRepository`**, `discoveryMode` |
| `RecordPublishedImageRequest` | `buildAttemptId`, **`digest`**, `tag`, `mediaType`, `sizeBytes`, `os`, `architecture`, `labels`, `verifyWithRegistry` |
| `UpdateEnvironmentRequest` | `deploymentTargetUrl`, `deploymentMechanism`, `requiresApproval`, `requiresProviderProtection`, `enforceQualityGate` |
| `InitiateDeploymentRequest` | **`environmentId`**, **`buildAttemptId`**, `containerImageId`, **`versionLabel`** |
| `DeploymentApprovalDecisionRequest` | `approved`, `providerProtectionVerified`, `comment` |
| `VerifyDeploymentRequest` | `executionSucceeded`, `reportedDeployedDigest`, `providerExecutionId`, `providerExecutionUrl`, `failureReason`, `releaseNotes` |
| `InitiateRollbackRequest` | **`failedDeploymentId`**, **`targetReleaseId`**, **`reason`** |
| `VerifyRollbackRequest` | `restorationSucceeded`, `verifiedRestoredDigest`, `providerExecutionId`, `failureReason` |

### Response and failure semantics

- Installation initiation returns `installation`, `installUrl` and `stateToken`. In the remaining installation paths `installationDbId` is the local row ID. The callback body takes GitHub’s numeric `installationId`. The repository registration field `githubInstallationId` refers to the local installation row.
- A trigger or rerun can return 201 with a failed or uncertain dispatch. Inspect both `dispatchStatus` and `status` in `BuildAttemptDto`. A health check can return 200 with `lastHealthStatus = UNHEALTHY`.
- Deployment verification returns `deployment` plus `release`. The controller uses an empty object when no release was created, even though the Angular method declares `ReleaseDto`. Check the outcome and presence of a release ID.
- [ApiExceptionHandler](../../../backend/src/main/java/com/neuroforge/nexus/api/ApiExceptionHandler.java) preserves `ResponseStatusException` status and reason. Validation or unreadable bodies produce 400, denied operations 403, integrity conflicts 409 and unexpected failures 500. Handled errors include `success: false`, `message`, `error.code`, `error.details`, `timestamp` and `requestId`, also sent as `X-Request-Id`. Security filter responses can differ.
- Untranslated upstream HTTP failures can reach the shared identity-provider error handler and produce misleading Keycloak wording for CI/CD failures. It maps upstream 409 to 409, other HTTP responses to 502 and connection failures to 503. Use the request ID and operation to identify the failing integration.

## What the providers exchange

### GitHub App and repository access

[GitHubIntegrationService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/github/GitHubIntegrationService.java) generates a UUID state against an active App connection. The configured slug produces an installation URL carrying state. Without it the service returns a generic `/apps` URL. See the [browser callback sequence](M3_FRONTEND_OPERATIONS.md#github-app-return-through-login) for query handling.

`handleCallback` locks by state. It rejects unknown state (404), an unrelated non-admin actor (403), cancellation or invalid ID (400), revoked or conflicting use (409) and an initial callback older than 30 minutes (410). A repeat for the same ID after initiation returns the existing record before the age check, subject to the preceding checks. Another row cannot claim the same installation ID.

The service sets `AUTHORIZED` in memory and saves `PENDING_APPROVAL`. It requests installation metadata only when credentials and App ID are present. Administrative approval writes `ACTIVE` directly. Disconnect revokes local installation and repository rows. No GitHub uninstall call appears in that method.

`GitHubApiClient` signs RS256 App JWTs from PKCS#8 or PKCS#1 PEM and requests installation access tokens. Repository, branch and workflow listings each request up to 100 items without subsequent page traversal. Registration accepts a supplied external ID and metadata. `reconcileRepository` looks up that ID, refreshes snapshots and marks missing installation access or lookup exceptions unavailable. The successful refresh path explicitly sets `ACTIVE` when the full name changes. A same-name refresh need not clear an earlier unavailable status.

### Actions execution identity

For an existing workflow, the following excerpt from the general CI definition shows the contract. Preserve its other triggers and jobs. A workflow that cannot accept the UUID input may reject dispatch. A matching title supports recovery when the dispatch response lacks an ID.

```yaml
run-name: ${{ inputs.neuroforge_correlation_uuid && format('NeuroForge {0}', inputs.neuroforge_correlation_uuid) || '' }}
on:
  workflow_dispatch:
    inputs:
      neuroforge_correlation_uuid:
        description: NeuroForge BuildAttempt correlation UUID
        required: false
        type: string
```

[GitHubApiClient](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/github/GitHubApiClient.java) accepts a workflow filename, a `.github/workflows/` path or a numeric ID. Dispatch sends `ref`, `inputs.neuroforge_correlation_uuid` and top-level `return_run_details: true`. A positive, unclaimed `workflow_run_id` can bind immediately. An empty accepted response leaves the ID pending.

1. Without an ID, `BuildExecutionService.reconcileGitHubAttempt` queries dispatches for the configured workflow and build branch from five minutes before attempt creation. It refuses incomplete listings and searches exceeding 1,000 results.
2. [GitHubWorkflowRun.matches](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/github/GitHubWorkflowRun.java) checks the event, repository ID, branch and workflow ID or path. Discovery requires the exact title `NeuroForge <uuid>` or matching input. Contradictory UUID evidence fails. A bound run must match its stored ID.
3. Exactly one distinct candidate permits a details query. Verification requires positive ID and `run_attempt`, a recognized status and no older provider attempt. It rejects a return to queued from in-progress within the same provider attempt. An unchanged-row lock and a second claim check protect the update.
4. Queued, waiting, requested and pending map to `QUEUED`. Running work maps to `IN_PROGRESS`. Success and cancellation map to `SUCCEEDED` and `CANCELLED`. Failure, timeout, action required, startup failure and stale map to `FAILED`. Unknown conclusions leave reconciliation incomplete.
5. Missing or ambiguous matches, contradictory details and provider 404 yield 409. Other GitHub client failures in reconciliation yield 502. Reconciliation never dispatches. A new run name cannot retroactively supply missing correlation evidence.

### Jenkins

[JenkinsApiClient](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/jenkins/JenkinsApiClient.java) uses username/token Basic authentication when configured. The jobs query requests top-level jobs and one nested job list. Flattening the response cannot discover arbitrary folder depth. Parameter definitions are a separate lookup by `jobPath`.

The execution service injects `NEUROFORGE_CORRELATION_UUID` into the parameter map, leading to `buildWithParameters`. It does not automatically translate the NeuroForge branch into a Jenkins SCM selection. The job must implement any branch mapping. The client extracts the queue ID from `Location`. Polling follows `/queue/item/{id}/api/json` to `executable.number` and queries that job build. A cancelled queue item ends the attempt. `SUCCESS` succeeds, `ABORTED` cancels, `FAILURE` and `UNSTABLE` fail. Building or a null result remains in progress. Unknown results become `OUTCOME_UNKNOWN`.

### SonarQube Server

[SonarQubeApiClient](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/sonarqube/SonarQubeApiClient.java) uses the active connection's decrypted User Token as the Basic username with an empty password. Only a credential probe uses a supplied candidate. Follow the [rotation procedure](M3_SECURITY_AND_SETUP.md#rotate-and-verify-connection-8) to replace it. Scanner execution retains the separate CI credential.

For connection `8`, credential replacement and health require `valid=true` from `/api/authentication/validate`, login `neuroforge-integration` from `/api/users/current` and a matching project (`qualifier=TRK`) from `/api/components/show` for every active key, including `neuroforge-nexus`. The pre-registration authentication check alone cannot certify this access.

| SonarQube Server 26.12 endpoint | Permission and purpose |
|---|---|
| `/api/components/show?component=...` | Project Browse for project identity. |
| `/api/measures/component?component=...` | Project Browse or Execute Analysis for current measures. These describe the project and may reflect another run. |
| `/api/ce/task?id=...` | Execute Analysis at project scope suffices for its tasks. Global Execute Analysis or applicable administration also qualifies. Browse alone is insufficient. |
| `/api/qualitygates/project_status?analysisId=...` | Project Browse or Execute Analysis suffices for an exact gate. |
| `/api/projects/search` | Administer System for administrative discovery. Use a known project key for the ordinary integration. |
| `/api/permissions/groups` and `/api/ce/activity` | System administration or project administration for an appropriately scoped project query. Neither endpoint participates in credential validation or health. |

Keep administrative operations restricted. No SonarQube administrator grant is necessary for routine reads. Upstream 401 and 403 responses become HTTP 502 with a SonarQube authentication or authorization message. Nexus authorization still applies separately. Health records failures in the connection DTO. Upstream response bodies are excluded from these messages.

[SonarQubeService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/sonarqube/SonarQubeService.java) checks the evidence server, task ID and project key when polling. Pending and in-progress tasks stay pending. A successful task must supply a nonempty analysis ID consistent with any recorded ID. That ID selects the quality gate. `OK` maps to passed, `ERROR` to failed and other gate values to unknown. A failed or canceled task records failure. A project-wide gate cannot prove the result for a specific analysis.

### Completed analysis reports

Open **Code Analysis → Independent runs → View report** on a completed run. The run header identifies the branch, commit, attempt, CE task, analysis ID and completion time. The existing **Current project measures** action still reads the current component summary.

`GET /api/v1/code-analysis/projects/{projectId}/runs/{runId}/report/{section}` requires project access. Nexus checks the completed run, authenticated analysis, repository, active association, server and identifiers before using the approved SonarQube connection. The browser supplies neither an analysis ID nor provider credentials. Report data is retrieved on demand without changing stored results.

| Section | SonarQube request | Scope |
|---|---|---|
| `GATE` | `/api/qualitygates/project_status?analysisId=…` | Exact analysis verdict, conditions, values, comparators and thresholds |
| `ISSUES` | `/api/issues/search?components=…&resolved=false` | Current unresolved project findings, severity, type, rule, message and available locations |
| `FILES` | `/api/measures/component_tree?component=…&qualifiers=FIL&metricKeys=…` | Current per-file coverage, uncovered and coverable line counts, duplication density, lines and blocks |
| `LINES` | `/api/sources/lines?key=…&from=…&to=…` | Current zero-hit and duplicated line numbers for a file verified against the selected project page. Requires source access. Nexus omits code and SCM metadata. |
| `HOTSPOTS` | `/api/hotspots/search?project=…` | Current security category, probability, review status and available resolution |
| `HISTORY` | `/api/measures/search_history?component=…&metrics=…` | Retained project trends aligned by SonarQube timestamp. Missing values remain absent. |

The response data contains `rows`, `total`, `more` and optional `gateStatus`. Project sections accept a one-based `page` with 25 items per page. For `LINES`, send the original file page, URL-encoded file key in `file`, and a one-based `linePage` for 200 source lines at a time. Line windows have no total count. Provider permissions and retention can limit individual sections. Project views may change after a run, even when its exact gate is still available. No historical issue or source snapshot is inferred from the current project.

For an unexpected 0% coverage result, inspect the matching Jenkins log for JaCoCo execution data, XML generation and the scanner import. Zero recorded hits alone cannot distinguish a missing report from untested code.

### Standalone Jenkins analysis

After `NeuroForge-Code-Analysis` succeeds, Nexus verifies the queue and build numbers and reads `artifact/backend/sonar.json` from that build. The job must archive the file before reporting success. A missing archive (404), access denial (401/403) or redirect fails the run with `JENKINS_ARTIFACT_HTTP_<status>`. Rate limits and server errors remain retryable until the evidence deadline. The first poll after expiry records the timeout before attempting retrieval.

When Docker and the backend use different addresses for the same SonarQube instance, configure `cicd.sonar-accounts.<connection-id>.jenkins-scanner-url` only after verifying the mapping. For connection 8, the agent uses `http://nexus-sonarqube:9000` and Windows uses `http://localhost:9000`. This alternate identity applies only to the standalone Jenkins job with the configured connection, base URL and project key. All CE and quality gate requests use the approved provider connection.

### Registry and artifact evidence

[ContainerRegistryClient](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/ContainerRegistryClient.java) uses Basic credentials or a supplied bearer token. It reads `/v2/_catalog?n=100`, tags and manifests. Compatibility with a specific registry’s catalog and authentication flow is **UNVERIFIED**.

`ContainerArtifactService.discoverImagesFromRegistry` skips responses without `Docker-Content-Digest`. It upserts by repository and digest, stores the tag, media type and manifest config size, and marks the record available and verified. Config size is distinct from the full image size. Multiple tags for one digest can replace the displayed tag.

`recordPublishedImage` accepts a digest and optional same-project attempt. Its format check requires a trimmed `sha256:` prefix and at least 15 characters. It does not validate all 64 hex digits. With `verifyWithRegistry` enabled, a successful manifest HEAD sets verification. A failed check yields `UNVERIFIED`. Skipping the check can yield `AVAILABLE` with `digestVerified=false`. Neither path independently proves which build produced an image.

## What the supplied pipelines actually do

| File | Configured behaviour | Boundary |
|---|---|---|
| [neuroforge-ci.yml](../../../.github/workflows/neuroforge-ci.yml) | Push, pull request and manual triggers. Optional UUID in run name. Java 25 Maven verify and report upload, Node 22 Angular build, optional SonarQube job, Compose validation and Keycloak build. | Same-ref concurrency can cancel earlier runs. Angular tests and backend image publishing are absent. |
| [neuroforge-m3-cicd.yml](../../../.github/workflows/neuroforge-m3-cicd.yml) | Manual dispatch requires the UUID. Declares Maven tests, conditional SonarQube scanner and conditional image push tagged by Git SHA with `org.neuroforge.correlation_uuid`. | The scanner condition references a secret directly. Workflow acceptance and publishing are **UNVERIFIED**. No registry login step. The environment input does not select a deployment. |
| [Jenkinsfile](../../../Jenkinsfile) | Backend Maven tests, scanner when `SONAR_HOST_URL` is present, Docker build and push when `OCI_IMAGE_REPO` is set. Tags with build number and labels with the UUID. | Relies on agent tools, Sonar credentials and registry access. `TARGET_ENV` has no deployment stage. |
| [backend/Dockerfile](../../../backend/Dockerfile) | Java 25 Maven package with tests skipped, then a Java 25 Alpine JRE running the JAR as `neuroforge`. Exposes 8081. | Image construction alone supplies no running service, database, registry login or publication report. |

**NOT IMPLEMENTED in these definitions** — submitting the CE task ID or published digest to Nexus, uploading per-stage results into M3, dispatching a deployment or restoring a target artifact. The correlation label is metadata. No automatic ingestion path from that label to `ContainerImage.buildAttempt` was found.
