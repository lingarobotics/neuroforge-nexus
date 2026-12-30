# M3 Integrations and REST API

This document defines the shared REST API contract for NeuroForge Nexus Milestone 3 (M3). It provides the endpoint inventory, authorization requirements, request contracts, response semantics and links to provider-specific integration documentation.

Use the [M3 implementation overview](M3_IMPLEMENTATION_OVERVIEW.md) to understand the execution lifecycle. Refer to [security and setup](M3_SECURITY_AND_SETUP.md) for identity, credential management and webhook processing, and the [frontend operations guide](M3_FRONTEND_OPERATIONS.md) for the Angular controls.

Provider-specific implementation details are maintained separately:

- [GitHub Actions](github-actions/GITHUB_ACTIONS_INTEGRATION.md)
- [Jenkins](jenkins/JENKINS_INTEGRATION.md)
- [SonarQube](sonarqube/SONARQUBE_INTEGRATION.md)
- [Docker and OCI registry](docker/registry/OCI_REGISTRY.md)

---

## 1. REST API conventions

### 1.1 API scope

The [CI/CD controllers and request models](../../../backend/src/main/java/com/neuroforge/nexus/cicd/api/) expose **61 method and path pairs** under the base path:

`/api/v1/cicd`

Prefix each endpoint in the route inventory with this base path.

- The first 58 endpoints use the normal JWT security filter chain.
- The final three endpoints receive provider webhooks.
- **IMPLEMENTED** indicates that a request handler exists. It does not independently establish successful external provider execution or end-to-end integration behavior.

Successful responses from the first three controllers use the following envelope:

| Field | Description |
|---|---|
| `success` | Operation outcome indicator. |
| `message` | Response message. |
| `data` | Operation result. |
| `timestamp` | Response timestamp. |
| `requestId` | Request correlation identifier. |

The route inventory specifies the HTTP status and the expected `data` type. `object` represents a map.

Unless otherwise indicated, the Input column identifies a JSON request record. Query parameters are explicitly marked. A trailing `?` indicates an optional argument, and a value following `=` indicates a default. The pipeline trigger request body is optional.

### 1.2 Authorization model

The access codes used in the route inventory represent the following authorization requirements.

| Access code | Required scope |
|---|---|
| JWT | Authenticated through the main security filter chain. No controller-level employee lookup is performed by this handler. |
| U | JWT authentication and a mapped, non-terminated employee. |
| A | Administrator. |
| Initiate | Administrator, project manager or DevOps engineer. Installation initiation does not require a project argument. |
| Owner | Initiating employee or administrator, subject to callback state validation. |
| P | Employee with project access through administration, ownership or current membership. |
| Reg | Active project, P and administrator or project manager. |
| Ops | Active project, P and one of the three installation initiator roles. |
| Rec | Active project, P and administrator or DevOps engineer. |
| Decide | Active project, P and an actor different from the initiator. Production allows administrators or project managers. Other environments also allow DevOps engineers. |

### 1.3 Angular client coverage

The Angular column identifies whether a corresponding method exists in [CicdApiService](../../../frontend/src/app/core/services/cicd-api.service.ts).

A client method does not necessarily have a visible dashboard control. The shared employee-directory request is outside this route inventory.

---

## 2. Endpoint inventory

All paths in the following tables are relative to `/api/v1/cicd`.

### 2.1 Connections, installations and repositories

Controller: `CicdConnectionController`

| Method and path | Input | Result | Access | Angular |
|---|---|---|---|---|
| `GET /connections` | Query `providerType?` | 200 `List<ProviderConnectionDto>` | JWT | Yes |
| `POST /connections` | `RegisterConnectionRequest` | 201 `ProviderConnectionDto` | A | Yes |
| `POST /connections/{connectionId}/approve` | Query `approvePrivateHost=false` | 200 `ProviderConnectionDto` | A | Yes |
| `POST /connections/{connectionId}/rotate-secret` | `RotateConnectionSecretRequest` | 200 `ProviderConnectionDto` | A | Yes |
| `POST /connections/{connectionId}/revoke` | None | 200 `ProviderConnectionDto` | A | Yes |
| `POST /connections/{connectionId}/health-check` | None | 200 `ProviderConnectionDto` | U | Yes |
| `GET /github/installations` | None | 200 `List<GitHubInstallationDto>` | JWT | Yes |
| `POST /github/installations/initiate` | Query `connectionId` | 201 `object` | Initiate | Yes |
| `POST /github/installations/callback` | `GitHubCallbackRequest` | 200 `GitHubInstallationDto` | Owner | Yes |
| `POST /github/installations/{installationDbId}/approve` | None | 200 `GitHubInstallationDto` | A | Yes |
| `POST /github/installations/{installationDbId}/disconnect` | None | 200 `GitHubInstallationDto` | A | Yes |
| `GET /github/installations/{installationDbId}/repositories` | None | 200 `List<object>` | JWT | Yes |
| `GET /projects/{projectId}/repositories` | None | 200 `List<RepositoryIntegrationDto>` | P | Yes |
| `POST /projects/{projectId}/repositories` | `RegisterRepositoryRequest` | 201 `RepositoryIntegrationDto` | Reg | Yes |
| `POST /repositories/{repositoryId}/reconcile` | None | 200 `RepositoryIntegrationDto` | P | Yes |
| `GET /repositories/{repositoryId}/branches` | None | 200 `List<object>` | P | — |
| `GET /repositories/{repositoryId}/workflows` | None | 200 `List<object>` | P | — |
| `GET /jenkins/connections/{connectionId}/jobs` | None | 200 `List<object>` | JWT | — |
| `GET /jenkins/connections/{connectionId}/parameters` | Query `jobPath` | 200 `List<object>` | JWT | — |

Provider-specific connection and execution behavior is documented in the [GitHub Actions integration guide](github-actions/GITHUB_ACTIONS_INTEGRATION.md) and [Jenkins integration guide](jenkins/JENKINS_INTEGRATION.md).

### 2.2 Pipelines, builds and dashboard

Controller: `CicdPipelineAndBuildController`

| Method and path | Input | Result | Access | Angular |
|---|---|---|---|---|
| `GET /projects/{projectId}/dashboard` | None | 200 `DashboardSummary` | P | Yes |
| `GET /projects/{projectId}/pipelines` | None | 200 `List<PipelineDto>` | P | Yes |
| `POST /projects/{projectId}/pipelines` | `CreatePipelineRequest` | 201 `PipelineDto` | Ops | Yes |
| `GET /pipelines/{pipelineId}` | None | 200 `PipelineDto` | P | — |
| `PATCH /pipelines/{pipelineId}` | `UpdatePipelineRequest` | 200 `PipelineDto` | Ops | — |
| `GET /pipelines/{pipelineId}/revisions` | None | 200 `List<PipelineRevisionDto>` | P | — |
| `POST /pipelines/{pipelineId}/approve` | Query `enableImmediately=true` | 200 `PipelineDto` | A | Yes |
| `POST /pipelines/{pipelineId}/enabled` | Query `enabled` | 200 `PipelineDto` | Ops | Yes |
| `GET /projects/{projectId}/builds` | None | 200 `List<BuildDto>` | P | Yes |
| `POST /pipelines/{pipelineId}/trigger` | Optional `TriggerBuildRequest` | 201 `BuildAttemptDto` | Ops | Yes |
| `GET /builds/{buildId}/attempts` | None | 200 `List<BuildAttemptDto>` | P | Yes |
| `POST /builds/{buildId}/rerun` | None | 201 `BuildAttemptDto` | Ops | Yes |
| `GET /attempts/{attemptId}/stages` | None | 200 `List<PipelineStageDto>` | P | — |
| `POST /attempts/{attemptId}/cancel` | None | 200 `BuildAttemptDto` | Ops | Yes |
| `POST /attempts/{attemptId}/reconcile` | None | 200 `BuildAttemptDto` | P | Yes |
| `POST /attempts/{attemptId}/recover` | `RecoverAttemptRequest` | 200 `BuildAttemptDto` | Rec | Yes |

### 2.3 Quality and container images

Controller: `CicdQualityAndArtifactController`

| Method and path | Input | Result | Access | Angular |
|---|---|---|---|---|
| `GET /sonarqube/connections/{connectionId}/projects` | None | 200 `List<object>` | U | — |
| `GET /projects/{projectId}/sonarqube/associations` | None | 200 `List<SonarAssociationDto>` | P | Yes |
| `POST /projects/{projectId}/sonarqube/associations` | `AssociateSonarProjectRequest` | 201 `SonarAssociationDto` | Ops | Yes |
| `GET /projects/{projectId}/sonarqube/analyses` | None | 200 `List<SonarAnalysisDto>` | P | Yes |
| `POST /sonarqube/analyses` | `RecordSonarAnalysisRequest` | 201 `SonarAnalysisDto` | P | — |
| `POST /sonarqube/analyses/{analysisId}/refresh` | None | 200 `SonarAnalysisDto` | P | Yes |
| `GET /docker/connections/{connectionId}/repositories` | None | 200 `List<String>` | U | — |
| `GET /projects/{projectId}/docker/repositories` | None | 200 `List<ContainerImageRepoDto>` | P | Yes |
| `POST /projects/{projectId}/docker/repositories` | `AssociateImageRepoRequest` | 201 `ContainerImageRepoDto` | Ops | Yes |
| `GET /projects/{projectId}/docker/images` | None | 200 `List<ContainerImageDto>` | P | Yes |
| `POST /docker/repositories/{imageRepositoryId}/discover` | None | 200 `List<ContainerImageDto>` | P | Yes |
| `POST /docker/repositories/{imageRepositoryId}/images` | `RecordPublishedImageRequest` | 201 `ContainerImageDto` | P | — |

The project-scoped image association and publication endpoints represent the historical M3 artifact integration. They are distinct from the newer read-only OCI inventory functionality. See [M3 registry publication](docker/registry/M3_REGISTRY_PUBLICATION.md) and [OCI registry inventory](docker/registry/OCI_REGISTRY.md).

### 2.4 Environments, delivery and releases

Controller: `CicdQualityAndArtifactController`

| Method and path | Input | Result | Access | Angular |
|---|---|---|---|---|
| `GET /projects/{projectId}/environments` | None | 200 `List<EnvironmentDto>` | P | Yes |
| `PATCH /environments/{environmentId}` | `UpdateEnvironmentRequest` | 200 `EnvironmentDto` | Ops | — |
| `GET /projects/{projectId}/deployments` | None | 200 `List<DeploymentDto>` | P | Yes |
| `POST /deployments` | `InitiateDeploymentRequest` | 201 `DeploymentDto` | Ops | Yes |
| `GET /deployments/{deploymentId}/approvals` | None | 200 `List<DeploymentApprovalDto>` | P | — |
| `POST /deployments/{deploymentId}/approval-decision` | `DeploymentApprovalDecisionRequest` | 200 `DeploymentDto` | Decide | Yes |
| `POST /deployments/{deploymentId}/verify` | `VerifyDeploymentRequest` | 200 `object` | Ops | Yes |
| `GET /projects/{projectId}/releases` | None | 200 `List<ReleaseDto>` | P | Yes |
| `GET /projects/{projectId}/rollbacks` | None | 200 `List<RollbackDto>` | P | Yes |
| `POST /rollbacks` | `InitiateRollbackRequest` | 201 `RollbackDto` | Ops | Yes |
| `POST /rollbacks/{rollbackId}/verify` | `VerifyRollbackRequest` | 200 `RollbackDto` | Ops | Yes |

### 2.5 Inbound webhooks

Controller: `CicdWebhookController`

The controller reads a raw JSON request body. When the service returns an event, the response uses HTTP 200 and includes `deliveryId`, `status` and `note`.

| Method and path | Delivery header | Additional headers |
|---|---|---|
| `POST /webhooks/github` | `X-GitHub-Delivery` | `X-GitHub-Event`, `X-Hub-Signature-256` |
| `POST /webhooks/jenkins` | `X-Jenkins-Delivery` | `X-NeuroForge-Webhook-Secret` |
| `POST /webhooks/sonarqube` | `X-SonarQube-Delivery` | `X-Sonar-Webhook-HMAC-SHA256` |

See [webhook authentication and replay](M3_SECURITY_AND_SETUP.md#webhook-authentication-and-replay) for signature validation, duplicate delivery and failure behavior.

---

## 3. JSON request contracts

Fields in **bold** carry `@NotBlank` or `@NotNull` annotations on validated requests.

Service-level rules impose additional conditions, including requirements for a Jenkins connection, a positive installation ID or a matching project. Decision and outcome booleans should be supplied explicitly. Fields without validation annotations may still be required for a meaningful operation.

| Request record | JSON fields |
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

---

## 4. Response and failure semantics

### 4.1 Installation identifiers

Installation initiation returns `installation`, `installUrl` and `stateToken`.

For subsequent installation operations, `installationDbId` identifies the local database row. The callback request instead uses GitHub's numeric `installationId`.

The `githubInstallationId` field in repository registration refers to the local installation row, not GitHub's external installation identifier.

### 4.2 Dispatch and health outcomes

A pipeline trigger or rerun can return HTTP 201 even when dispatch has failed or its outcome is uncertain.

Inspect both `dispatchStatus` and `status` in the returned `BuildAttemptDto`.

Similarly, a connection health-check request can return HTTP 200 while the resulting DTO reports:

`lastHealthStatus = UNHEALTHY`

The HTTP response status therefore does not independently establish successful provider communication.

### 4.3 Deployment verification

Deployment verification returns `deployment` and `release`.

When no release was created, the controller returns an empty object for `release`, despite the Angular method declaring `ReleaseDto`.

Clients should inspect the operation outcome and the presence of a release ID rather than assuming that a successful HTTP response always contains a created release.

### 4.4 Exception handling

[ApiExceptionHandler](../../../backend/src/main/java/com/neuroforge/nexus/api/ApiExceptionHandler.java) preserves the status and reason of `ResponseStatusException`.

The documented shared error behavior is:

| Failure | HTTP status |
|---|---:|
| Validation failure or unreadable request body | 400 |
| Denied operation | 403 |
| Integrity conflict | 409 |
| Unexpected failure | 500 |

Handled error responses contain:

- `success: false`
- `message`
- `error.code`
- `error.details`
- `timestamp`
- `requestId`

The request ID is also returned in the `X-Request-Id` response header.

Security filter responses may use a different response structure.

### 4.5 Upstream provider failures

Untranslated upstream HTTP failures can reach the shared identity-provider error handler. In those cases, CI/CD failures may receive misleading Keycloak-related wording.

The handler maps:

| Upstream condition | Resulting HTTP status |
|---|---:|
| Upstream HTTP 409 | 409 |
| Other upstream HTTP response | 502 |
| Connection failure | 503 |

Use the request ID and operation context to identify the failing integration. Do not infer the failing provider from the error message alone.

---

## 5. Feature-specific integration documentation

The following documents contain provider-specific behavior, execution flows, configuration requirements and implementation boundaries.

| Integration area | Documentation |
|---|---|
| GitHub App installation, repository access and Actions execution | [GitHub Actions integration](github-actions/GITHUB_ACTIONS_INTEGRATION.md) |
| GitHub Actions workflow definitions and BuildAttempt correlation | [GitHub Actions pipeline reference](github-actions/GITHUB_ACTIONS_PIPELINE_REFERENCE.md) |
| Jenkins connection, job discovery, dispatch and reconciliation | [Jenkins integration](jenkins/JENKINS_INTEGRATION.md) |
| Jenkins pipeline behavior | [Jenkins pipeline reference](jenkins/JENKINS_PIPELINE_REFERENCE.md) |
| Standalone Jenkins SonarQube evidence retrieval | [Jenkins SonarQube analysis](jenkins/JENKINS_SONARQUBE_ANALYSIS.md) |
| SonarQube Server connection, task and quality-gate behavior | [SonarQube integration](sonarqube/SONARQUBE_INTEGRATION.md) |
| Completed SonarQube analysis reports and data semantics | [SonarQube analysis reports](sonarqube/SONARQUBE_ANALYSIS_REPORTS.md) |
| Historical project-scoped registry discovery and publication | [M3 registry publication](docker/registry/M3_REGISTRY_PUBLICATION.md) |
| Current read-only OCI inventory architecture | [OCI registry inventory](docker/registry/OCI_REGISTRY.md) |

---

## 6. Supplied pipeline and container definitions

The provider-specific workflow and pipeline definitions are documented in their respective feature guides:

- [GitHub Actions pipeline reference](github-actions/GITHUB_ACTIONS_PIPELINE_REFERENCE.md) covers `neuroforge-ci.yml` and `neuroforge-m3-cicd.yml`.
- [Jenkins pipeline reference](jenkins/JENKINS_PIPELINE_REFERENCE.md) covers the root `Jenkinsfile`.

The checked-in backend container definition is:

| File | Configured behavior | Implementation boundary |
|---|---|---|
| [backend/Dockerfile](../../../backend/Dockerfile) | Uses Java 25 Maven to package the application with tests skipped, followed by a Java 25 Alpine JRE runtime. Runs the JAR as `neuroforge` and exposes port 8081. | Building the image does not provide a running service, database, registry authentication or publication report. |

### 6.1 Explicit implementation boundaries

**NOT IMPLEMENTED in the checked-in pipeline definitions:**

- Submitting the SonarQube Compute Engine task ID or published image digest to Nexus.
- Uploading per-stage execution results into M3.
- Dispatching a deployment.
- Restoring a target artifact.

The correlation UUID label is metadata. No automatic ingestion path from that label to `ContainerImage.buildAttempt` was identified.

These boundaries distinguish pipeline-side execution and metadata from the separate evidence ingestion and deployment workflows exposed by the M3 API.