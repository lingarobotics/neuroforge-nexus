# NeuroForge Nexus M3 implementation overview

**Scope** — `feature/milestone-three-implementation` working tree, reviewed 24 December 2026. This includes local M3 files outside the recorded commit. The [architecture decision record](M3_ARCHITECTURE_DECISION_RECORD.md) preserves design intent. The [verification matrix](M3_VERIFICATION_AND_TRACEABILITY.md) distinguishes source implementation, historical observations and outstanding acceptance evidence.

M3 adds engineering operations to M2 projects. A team can register a repository, configure an approved pipeline, dispatch a build and track each attempt. **A successful build does not establish that an image was published, a quality gate passed or an environment changed.** Each of those conclusions requires separate evidence.

| Reader | Start here |
|---|---|
| Operator or frontend engineer | [Dashboard, callback and visible controls](M3_FRONTEND_OPERATIONS.md) |
| Backend or database engineer | [Service boundaries and migration history](M3_BACKEND_AND_DATABASE.md) · [Table and constraint reference](M3_SCHEMA_REFERENCE.md) |
| Integration engineer | [Provider exchanges, REST endpoints and JSON contracts](M3_INTEGRATIONS_AND_API.md) |
| Administrator or security reviewer | [Local configuration, permissions and webhook trust](M3_SECURITY_AND_SETUP.md) |
| Reviewer | [Decisions and deviations](M3_ARCHITECTURE_DECISION_RECORD.md#10-implementation-review) · [Acceptance evidence](M3_VERIFICATION_AND_TRACEABILITY.md) |

## System boundaries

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

GitHub App authorization grants repository access. GitHub Actions and Jenkins are execution providers. SonarQube Server supplies analysis results and an OCI registry supplies image metadata. Dashed paths depend on pipeline configuration. The checked-in pipelines do not automatically give Nexus a scanner task ID or a published digest. No external deployment executor appears in the delivery service. GitHub Enterprise Server, SonarQube Cloud and direct Docker Engine management remain outside the ADR scope.

## How a build reaches a provider

The [backend guide](M3_BACKEND_AND_DATABASE.md#from-a-project-to-an-execution) explains repository responsibility, revision approval and transaction boundaries. [BuildExecutionService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/service/BuildExecutionService.java) records the logical build separately from an execution attempt so a rerun retains prior evidence.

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

The service injects `neuroforge_correlation_uuid` for Actions or `NEUROFORGE_CORRELATION_UUID` for Jenkins. GitHub can accept a dispatch without returning an ID. A missing Jenkins queue ID leaves an uncertain outcome. An upstream HTTP exception is recorded as a dispatch failure. Explicit application precondition exceptions propagate and can roll back the transaction. The sequence shows returned attempts only.

### Which operation should an operator choose?

| Situation | Operation and effect |
|---|---|
| Accepted, no GitHub ID yet | **Reconcile** or allow the scheduler to poll. Discovery requires a unique matching run. Timing or the latest run alone cannot establish identity. |
| Known Jenkins queue | Poll the queue until an executable build number appears, then poll that job. Without a queue or build number this path cannot discover the execution. |
| Pending webhook | GitHub workflow events update a single already-bound run. Jenkins uses the UUID and shared secret. SonarQube uses an existing CE task. [Webhook processing](M3_SECURITY_AND_SETUP.md#webhook-authentication-and-replay) explains the different trust checks. |
| Cancellation requested | The service calls GitHub cancel, Jenkins stop or queue cancellation when the corresponding identifier exists. It can write `CANCELLED` with no provider call if identity is missing. Even an accepted cancel request does not confirm remote termination. |
| Outcome remains uncertain | **Recover** records an operator-supplied status, note, employee and time. It requires `OUTCOME_UNKNOWN` or `DISPATCH_UNCERTAIN` and rejects a null or queued resolution. It does not query a provider or clear the dispatch flag. |
| Another execution is needed | **Rerun** creates a new attempt and UUID. The latest attempt must be terminal and its dispatch resolved. A terminal operator resolution can still leave `DISPATCH_UNCERTAIN`, blocking rerun. Ordinary reconciliation returns terminal attempts unchanged. |

A successful reconciliation updates `lastReconciledAt` and synchronizes the latest attempt’s parent. A terminal status stops normal polling. GitHub verification can convert an uncertain dispatch to dispatched. The Jenkins status mapping does not perform this repair. A stored `SUCCEEDED` may therefore be provider-derived or operator-recorded. Inspect recovery fields and provider evidence.

## Analysis and image evidence

**PARTIALLY IMPLEMENTED.** [SonarQubeService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/sonarqube/SonarQubeService.java) and [ContainerArtifactService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/ContainerArtifactService.java) accept evidence separately from build completion.

- An analysis links an association and an attempt. Its lifecycle and gate are separate. When an environment enforces quality, `DISABLED` and `WARN_ONLY` allow progression. Both blocking policies require the newest analysis by ID for that attempt to be `COMPLETED` and `PASSED`. A missing result blocks. The lookup does not filter by configured association.
- Image discovery can populate images without a producing attempt. Publication recording accepts an optional same-project attempt and optional registry check. The dashboard’s digest flag cannot establish that the selected attempt built the image.
- The [integration reference](M3_INTEGRATIONS_AND_API.md#what-the-supplied-pipelines-actually-do) distinguishes configured scanner and publishing steps from the missing evidence handoff.

## Delivery decisions and outcomes

[DeploymentAndReleaseService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/service/DeploymentAndReleaseService.java) implements policy checks and recording. **External deployment and rollback execution are NOT IMPLEMENTED in this path.** A target URL or `PIPELINE_DISPATCH` setting alone starts no external job.

1. **Initialize.** Listing environments creates development, testing, staging and production only when the project has none. Defaults enable quality enforcement for all, approval for staging and production, and provider protection for production. Updating policy cannot switch off production approval or provider protection. Quality enforcement is independently editable.
2. **Request.** `initiateDeployment` checks a same-project successful attempt and applicable gate. An image is optional. If supplied it must belong to the project. The service copies its digest without requiring verified availability or a link to this attempt. A gated request creates a pending approval. Otherwise the row starts `IN_PROGRESS`.
3. **Decide.** `decideApproval` requires a pending request and an eligible actor other than the initiator. The expiry interval defaults to 24 hours. Expired decisions raise 409. The method saves expired/cancelled states before raising a runtime exception inside a transaction, so persistence of those states cannot be assumed. Rejection cancels. Approval moves directly to `IN_PROGRESS` and requires the caller’s protection flag when configured. No provider protection API is consulted.
4. **Report.** `verifyAndRecordOutcome` rejects pending or cancelled deployments and accepts caller-supplied execution outcome, provider identifiers and digest. It does not require a fresh in-progress state. A successful record creates a release linked to the project, pipeline, build, attempt, deployment and optional latest analysis and image. A reused project version gets a `-d<deploymentId>` suffix.
5. **Request rollback.** `initiateRollback` requires the same project and a target release from another deployment. It does not require the same environment, a failed source status or a distinct approver. It records the actor as initiator and authorizer. The target digest comes from the target release image or its deployment’s intended digest.
6. **Report restoration.** `verifyRollback` records the supplied result. A successful record marks the original deployment `ROLLED_BACK`. No observed environment state or restoration call is required.

| Reported result | Expected digest | Reported digest | Recorded outcome |
|---|---|---|---|
| Failure | Any | Any | `FAILED` |
| Success | Present | Absent or different | `UNVERIFIED` and verification false |
| Success | Present | Equal after trimming | `SUCCEEDED` and verification true |
| Success | Null | Any or absent | `SUCCEEDED` and verification true **without comparison** |

The last row applies to both deployment and rollback and conflicts with ADR G and K. Treat those results as reported application state. Independent provider execution and observed artifact identity remain necessary for acceptance.
