# NeuroForge Nexus M3 Implementation Overview

**Scope:** `feature/milestone-three-implementation` working tree, reviewed 24 December 2026. This overview includes local M3 files outside the recorded commit.

The [Architecture Decision Record](M3_ARCHITECTURE_DECISION_RECORD.md) preserves the design intent. The [Verification and Traceability Matrix](M3_VERIFICATION_AND_TRACEABILITY.md) distinguishes source implementation, historical observations, and outstanding acceptance evidence.

M3 adds engineering operations to M2 projects. A team can register a repository, configure an approved pipeline, dispatch a build, and track each execution attempt.

**A successful build does not establish that an image was published, a quality gate passed, or an environment changed.** Each conclusion requires separate evidence.

## Documentation Guide

| Reader | Start here |
|---|---|
| Operator or frontend engineer | [Dashboard, callbacks, and visible controls](M3_FRONTEND_OPERATIONS.md) |
| Backend or database engineer | [Service boundaries and migration history](M3_BACKEND_AND_DATABASE.md) · [Table and constraint reference](M3_SCHEMA_REFERENCE.md) |
| Integration engineer | [Provider exchanges, REST endpoints, and JSON contracts](M3_INTEGRATIONS_AND_API.md) |
| Administrator or security reviewer | [Local configuration, permissions, and webhook trust](M3_SECURITY_AND_SETUP.md) |
| Reviewer | [Decisions and deviations](M3_ARCHITECTURE_DECISION_RECORD.md#10-implementation-review) · [Acceptance evidence](M3_VERIFICATION_AND_TRACEABILITY.md) |

## Feature-Owned Integration Guides

Feature-specific operational and implementation details are maintained alongside their respective integrations.

| Feature | Guide |
|---|---|
| GitHub App authorization and Actions execution | [GitHub integration](github-actions/GITHUB_ACTIONS_INTEGRATION.md) · [Actions pipeline reference](github-actions/GITHUB_ACTIONS_PIPELINE_REFERENCE.md) |
| Jenkins job execution and pipeline behavior | [Jenkins integration](jenkins/JENKINS_INTEGRATION.md) · [Jenkins pipeline reference](jenkins/JENKINS_PIPELINE_REFERENCE.md) |
| Jenkins-hosted standalone analysis evidence | [Jenkins SonarQube analysis](jenkins/JENKINS_SONARQUBE_ANALYSIS.md) |
| SonarQube connection, analysis, and reports | [SonarQube integration](sonarqube/SONARQUBE_INTEGRATION.md) · [Analysis reports](sonarqube/SONARQUBE_ANALYSIS_REPORTS.md) |
| Docker Engine, observability, and registry | [Docker architecture](docker/architecture/DOCKER_OBSERVABILITY_ARCHITECTURE.md) · [Engine verification](docker/engine/DOCKER_ENGINE_VERIFICATION.md) · [Collection failure](docker/observability/DOCKER_COLLECTION_FAILURE.md) · [Read-only OCI inventory](docker/registry/OCI_REGISTRY.md) · [Historical registry publication](docker/registry/M3_REGISTRY_PUBLICATION.md) |

## System Boundaries

The following diagram shows the primary M3 service boundaries and external integration paths.

```mermaid
flowchart LR
    UI["Angular /cicd"] -->|Bearer token| API["Spring /api/v1/cicd"]
    API --> S["Project and integration services"]
    WH["Provider webhook POSTs"] --> W["WebhookProcessingService"]
    W --> S
    P["Scheduled attempt reconciliation"] --> S
    S --> DB[("PostgreSQL · V15 entity tables")]
    S -->|Dispatch and poll| G["GitHub Actions or Jenkins"]
    S -->|Read task and gate| Q["SonarQube Server"]
    S -->|Read tags and manifests| R["OCI registry"]
    G -. optional scanner .-> Q
    G -. optional image push .-> R
    API --> D["DeploymentAndReleaseService"]
    D -->|Decisions and reported outcomes| DB
```

The integration responsibilities are distinct:

- **GitHub App authorization** grants repository access.
- **GitHub Actions and Jenkins** act as execution providers.
- **SonarQube Server** supplies analysis and quality-gate results.
- **OCI registries** supply image and manifest metadata.
- **DeploymentAndReleaseService** evaluates delivery policy and records decisions and reported outcomes.

Dashed paths depend on pipeline configuration. The checked-in pipelines do not automatically provide Nexus with a SonarQube scanner task ID or a published image digest.

No external deployment executor is present in the delivery service. GitHub Enterprise Server, SonarQube Cloud, and direct Docker Engine management remain outside the ADR scope.

## Build Execution Lifecycle

The [backend guide](M3_BACKEND_AND_DATABASE.md#from-a-project-to-an-execution) explains repository responsibility, revision approval, and transaction boundaries.

[BuildExecutionService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/service/BuildExecutionService.java) records the logical build separately from its execution attempts. A rerun therefore creates a new attempt while preserving prior attempt evidence.

### Dispatch Sequence

```mermaid
sequenceDiagram
    participant U as Authorized operator
    participant N as BuildExecutionService
    participant DB as PostgreSQL
    participant P as Execution provider

    U->>N: Trigger approved enabled pipeline
    N->>DB: Save build and flush attempt with UUID
    N->>P: Dispatch with provider-specific UUID input

    alt GitHub accepts
        P-->>N: Optional workflow run ID
        N->>DB: DISPATCHED and QUEUED
    else Jenkins returns queue identity
        P-->>N: Queue location
        N->>DB: DISPATCHED and QUEUED
    else HTTP rejection
        N->>DB: DISPATCH_FAILED and FAILED
    else Uncertain dispatch or missing Jenkins queue ID
        N->>DB: DISPATCH_UNCERTAIN and OUTCOME_UNKNOWN
    end

    N-->>U: Attempt DTO with both statuses
```

The service injects a correlation UUID using the provider-specific input:

| Provider | Correlation input |
|---|---|
| GitHub Actions | `neuroforge_correlation_uuid` |
| Jenkins | `NEUROFORGE_CORRELATION_UUID` |

Dispatch behavior differs by provider:

- GitHub can accept a dispatch without returning a workflow run ID.
- A missing Jenkins queue ID leaves the dispatch outcome uncertain.
- An upstream HTTP exception is recorded as a dispatch failure.
- Explicit application precondition exceptions propagate and can roll back the transaction.

The sequence describes attempts returned by the service. It does not imply that every accepted dispatch immediately has a provider execution identifier.

### Operator Operations and Their Effects

| Situation | Operation and effect |
|---|---|
| Accepted GitHub dispatch without a run ID | **Reconcile** or allow the scheduler to poll. Discovery requires a unique matching run. Timing or the latest run alone cannot establish identity. |
| Known Jenkins queue | Poll the queue until an executable build number appears, then poll that job. Without a queue or build number, this path cannot discover the execution. |
| Pending webhook | GitHub workflow events update a single already-bound run. Jenkins uses the UUID and shared secret. SonarQube uses an existing CE task. See [Webhook authentication and replay](M3_SECURITY_AND_SETUP.md#webhook-authentication-and-replay) for the different trust checks. |
| Cancellation requested | The service calls GitHub cancel, Jenkins stop, or queue cancellation when the corresponding identifier exists. It can write `CANCELLED` without a provider call if identity is missing. An accepted cancellation request does not confirm remote termination. |
| Outcome remains uncertain | **Recover** records an operator-supplied status, note, employee, and time. It requires `OUTCOME_UNKNOWN` or `DISPATCH_UNCERTAIN` and rejects a null or queued resolution. It does not query a provider or clear the dispatch flag. |
| Another execution is needed | **Rerun** creates a new attempt and UUID. The latest attempt must be terminal and its dispatch resolved. A terminal operator resolution can still leave `DISPATCH_UNCERTAIN`, blocking rerun. Ordinary reconciliation returns terminal attempts unchanged. |

### Reconciliation and Recovery Semantics

- Successful reconciliation updates `lastReconciledAt` and synchronizes the latest attempt's parent.
- A terminal status stops normal polling.
- GitHub verification can convert an uncertain dispatch to dispatched.
- The Jenkins status mapping does not perform this repair.
- A stored `SUCCEEDED` status may therefore be provider-derived or operator-recorded.

Inspect recovery fields and provider evidence before treating a terminal status as independently verified.

## Analysis and Image Evidence

<badge color="warning">Partially implemented</badge>

[SonarQubeService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/sonarqube/SonarQubeService.java) and [ContainerArtifactService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/ContainerArtifactService.java) accept evidence separately from build completion.

### Analysis and Quality Gates

- An analysis links an association and an execution attempt. Its lifecycle and quality-gate result are separate.
- When an environment enforces quality, `DISABLED` and `WARN_ONLY` allow progression.
- Both blocking policies require the newest analysis by ID for that attempt to be `COMPLETED` and `PASSED`.
- A missing result blocks progression.
- The lookup does not filter by the configured association.

### Image Discovery and Publication Evidence

- Image discovery can populate image records without identifying a producing attempt.
- Publication recording accepts an optional same-project attempt and an optional registry check.
- The dashboard's digest flag cannot establish that the selected attempt built the image.

The [integration reference](M3_INTEGRATIONS_AND_API.md#what-the-supplied-pipelines-actually-do) distinguishes configured scanner and publishing steps from the missing evidence handoff.

## Delivery Decisions and Reported Outcomes

[DeploymentAndReleaseService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/service/DeploymentAndReleaseService.java) implements delivery policy checks and outcome recording.

**External deployment and rollback execution are not implemented in this path.** A target URL or `PIPELINE_DISPATCH` setting alone does not start an external job.

### 1. Initialize Environments

Listing environments creates development, testing, staging, and production only when the project has none.

Default policies:

- Quality enforcement is enabled for all environments.
- Approval is required for staging and production.
- Provider protection is enabled for production.

Updating policy cannot disable production approval or provider protection. Quality enforcement is independently editable.

### 2. Request Deployment

`initiateDeployment` checks for a successful execution attempt belonging to the same project and evaluates the applicable quality gate.

- An image is optional.
- If supplied, the image must belong to the project.
- The service copies its digest without requiring verified availability or a link to the selected attempt.
- A gated request creates a pending approval.
- Otherwise, the deployment row starts in `IN_PROGRESS`.

### 3. Decide Approval

`decideApproval` requires a pending request and an eligible actor other than the initiator.

- The approval expiry interval defaults to 24 hours.
- Expired decisions raise HTTP 409.
- The method saves expired or cancelled states before raising a runtime exception inside a transaction. Persistence of those states therefore cannot be assumed.
- Rejection cancels the request.
- Approval moves the deployment directly to `IN_PROGRESS`.
- When provider protection is configured, the caller must supply the protection flag.

No provider protection API is consulted.

### 4. Report Deployment Outcome

`verifyAndRecordOutcome` rejects pending or cancelled deployments and accepts caller-supplied execution outcomes, provider identifiers, and digests.

- It does not require the deployment to be in a fresh `IN_PROGRESS` state.
- A successful record creates a release linked to the project, pipeline, build, attempt, deployment, and optional latest analysis and image.
- A reused project version receives a `-d<deploymentId>` suffix.

This records the supplied outcome. It does not independently execute or verify an external deployment.

### 5. Request Rollback

`initiateRollback` requires:

- The same project.
- A target release associated with another deployment.

It does not require the same environment, a failed source status, or a distinct approver. It records the actor as both initiator and authorizer.

The target digest comes from the target release image or its deployment's intended digest.

### 6. Report Rollback Outcome

`verifyRollback` records the supplied rollback result.

- A successful record marks the original deployment `ROLLED_BACK`.
- No observed environment state or restoration call is required.

### Reported Outcome and Digest Verification

Deployment and rollback recording use the following digest comparison behavior:

| Reported result | Expected digest | Reported digest | Recorded outcome |
|---|---|---|---|
| Failure | Any | Any | `FAILED` |
| Success | Present | Absent or different | `UNVERIFIED` and verification false |
| Success | Present | Equal after trimming | `SUCCEEDED` and verification true |
| Success | Null | Any or absent | `SUCCEEDED` and verification true **without comparison** |

The final row applies to both deployment and rollback. It conflicts with ADR G and K.

Treat these outcomes as reported application state. Independent provider execution evidence and observed artifact identity remain necessary for acceptance.