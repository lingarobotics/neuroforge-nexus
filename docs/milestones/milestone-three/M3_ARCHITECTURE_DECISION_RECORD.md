# NeuroForge Nexus M3
## Consolidated Architecture Decision Record (ADR)

**Document:** M3 Architecture Decision Record  
**Status:** Consolidated architecture baseline, pending final technical review  
**Decision owner:** NeuroForge project owner  
**Scope:** Milestone 3, CI/CD integration and engineering operations  
**Implementation status:** Not authorized by this document  
**Primary functional reference:** Infosys Springboard, Milestone 3 Practical Step-by-Step Implementation Guide

> **Reading this record.** Sections 1–9 preserve the original baseline, including its feasibility assessment, proposed sequence, approval status and historical working agreements. “Supported” describes intended scope. The [implementation review](#10-implementation-review) records what the current branch actually supplies. The named mentor guide is a historical reference and is absent from this directory.

---

# 1. Executive Summary

NeuroForge Nexus is Company A's internal project management and engineering operations platform.

Milestone 2 established project, sprint and task management. Milestone 3 extends the platform to manage engineering operations across external repositories, CI/CD execution, code-quality analysis, container images, deployments, releases and rollback.

M3 integrates four external technology domains:

| Integration | Architectural responsibility | Integration category |
|---|---|---|
| GitHub Actions | Workflow execution, build tracking and CI/CD operations | CI/CD execution provider |
| Jenkins | Job execution, build tracking and CI/CD operations | CI/CD execution provider |
| SonarQube | Static code analysis, quality metrics and quality gates | Code-quality platform |
| Docker / OCI registries | Container image discovery, metadata, artifact identity and registry management | Container artifact integration |

**Important architectural distinction:**

GitHub Actions and Jenkins execute pipelines. SonarQube performs code-quality analysis, normally invoked by one of the CI/CD execution providers. Docker images are built and published by those execution providers and stored in container registries. NeuroForge manages their metadata, build association and deployment artifact identity.

NeuroForge is not intended to replace GitHub, Jenkins, SonarQube, Docker or their underlying execution infrastructure.

The platform provides a unified management and visibility layer across these systems.

## 1.1 Supported integration scope

| Technology | M3 support |
|---|---|
| GitHub.com | Supported |
| GitHub Actions | Supported |
| Jenkins | Supported |
| SonarQube Server | Supported |
| Docker Hub | Supported |
| Private OCI-compatible registries | Supported |
| GitHub Enterprise Server (GHES) | Excluded from current M3 scope |
| SonarQube Cloud | Excluded from current M3 scope |
| Direct Docker Engine lifecycle management | Excluded from current M3 scope |

Private Jenkins hosting and private OCI-compatible registries may be supported through controlled, administrator-approved connection registration and secure outbound connectivity.

---

# 2. Consolidated Architectural Decisions

## A. Project and Employee Ownership

**Applies to:** NeuroForge shared platform layer.

1. A NeuroForge project represents an engineering project managed by Company A.
2. An active Project Manager or Administrator may be assigned as the formally responsible employee for repository integration.
3. The Project Manager is the operational owner; the Administrator retains supervisory and administrative authority.
4. Repository responsibility must be separate from the existing `Project.owner` field.
5. Track:
   - Repository integration creator.
   - Responsible employee.
   - Contributors.
   - Administrator supervisor.
   - Registering employee.
6. Only active projects may receive repository integrations.
7. Repository registration is restricted to Administrators and authorized Project Managers.
8. DevOps personnel cannot register repositories.
9. Permissions must distinguish repository registration, pipeline configuration, approval, build operations and production deployment approval.

The same project-level ownership and authorization model governs access to all four integration domains.

## B. GitHub App Authorization

**Applies to:** GitHub.com and GitHub Actions.

1. Use GitHub App installation-based authorization for GitHub.com.
2. Administrators, DevOps personnel and authorized Project Managers may initiate an installation.
3. A central installation may be reused across projects, subject to project authorization and repository access.
4. Only Administrators may disconnect the integration.
5. Approval lifecycle:

   `Initiated → Authorized → Pending Approval → Approved → Active`

6. Only Administrators may approve activation.
7. Validate callback state, initiating user/session, application identity, installation identity and access status.
8. Support all accessible repositories or explicitly selected repositories.
9. Prefer a dedicated secret manager. A protected server-side storage fallback may be used where necessary.
10. GitHub App private keys must never be exposed to Angular.
11. Use short-lived installation access tokens.
12. Minimum permissions:
    - Repository metadata: read.
    - Contents: read.
    - GitHub Actions: read/write, as required for workflow discovery and dispatch.
13. Do not grant organization administration, contents write or workflow-source write permissions without a separately justified requirement.
14. GHES authentication and private-host registration are outside current M3 scope.

GitHub Actions execution must remain distinct from GitHub repository authorization. The App provides authorized access; the Actions API provides workflow execution operations.

## C. Repository Identity and Lifecycle

**Applies to:** GitHub.com, GitHub Actions, Jenkins, SonarQube and Docker artifact association.

1. One external repository belongs to exactly one NeuroForge project.
2. A NeuroForge project may have multiple external repositories.
3. A monorepo remains one repository. Different folders may have separate pipeline configurations.
4. GitHub immutable repository ID is the primary identity for GitHub repositories.
5. Store owner, repository name and URL as synchronized snapshots.
6. Repository rename or transfer must be reconciled using immutable identity.
7. Revoked or deleted access must mark the integration unavailable or revoked while preserving historical records.
8. Existing sample PAT-based integrations are not automatically converted.
9. M3 begins with clean integration registration. No M1/M2 sample-data conversion is required.
10. Repository identity must be the common reference used to associate pipeline configurations, build attempts, SonarQube projects and container artifacts.

## D. Branch, Workflow and Pipeline Configuration

**Applies to:** GitHub Actions and Jenkins. SonarQube and Docker are associated with pipeline configuration as execution stages or outputs.

1. Branch selection is independent for each pipeline.
2. Discover provider branches and use the actual provider default branch as a suggestion. Never hardcode `main`.
3. Support automatic workflow/job discovery and a verified manual fallback.
4. Unsupported workflows must be displayed as unavailable or disabled, not presented as executable.
5. GitHub Actions workflows must support `workflow_dispatch` for NeuroForge-initiated execution.
6. DevOps personnel configure pipeline input mappings; Administrators approve them.
7. Distinguish:
   - Workflow author.
   - Pipeline configurator.
   - Pipeline validator.
   - Pipeline approver.
   - Pipeline executor.
8. Administrator approval does not grant GitHub source-write permission.
9. Validate input schemas during configuration and revalidate before every dispatch.
10. Support multiple pipeline configurations per repository.
11. Each pipeline configuration must identify:
    - Execution provider.
    - Provider workflow or Jenkins job.
    - Branch.
    - Optional folder/application path.
    - Input mappings and parameters.
    - Configuration revision.
    - Approval state.
    - Associated quality-analysis policy.
    - Associated image publication policy, where applicable.
12. Folders are pipeline scopes, not separate repositories.
13. SonarQube analysis and Docker image publication must be represented as associated pipeline operations, not additional execution providers.

## E. Build Execution, Correlation and Recovery

**Applies to:** GitHub Actions and Jenkins, with associated SonarQube and Docker evidence.

1. Generate a unique NeuroForge correlation UUID for every `BuildAttempt`.
2. Persist the logical Build and BuildAttempt before dispatch.
3. Pass the correlation UUID as supported provider metadata or a provider-specific parameter.
4. Capture the provider execution identifier after dispatch.
5. Correlate webhooks and polling results using validated provider-specific identity and correlation evidence.
6. Do not force GitHub execution IDs onto Jenkins or vice versa.
7. Never correlate by latest run, timestamp alone, repository name or approximate execution order.
8. An uncertain dispatch outcome must be recorded as `OUTCOME_UNKNOWN`.
9. Reconcile deterministic provider evidence before attempting recovery. Never blindly retry an uncertain dispatch.
10. A logical Build and its BuildAttempts are separate records.
11. Every rerun creates a new BuildAttempt and preserves previous history.
12. Use webhooks and scheduled reconciliation polling together.
13. Validate webhook signature, delivery ID, deduplication, provider installation/repository/workflow/job/execution identity and correlation.
14. Support idempotency, out-of-order delivery and monotonic state transitions.
15. Provide execution management:
    - Trigger.
    - View.
    - Cancel, where supported.
    - Rerun.
    - Attempt history.
    - Reconciliation.
    - Operator recovery.
16. Permission model:
    - `BUILD_TRIGGER`
    - `BUILD_VIEW`
    - `BUILD_CANCEL`
    - `BUILD_RERUN`
    - `BUILD_RECOVERY`
    - `PRODUCTION_DEPLOYMENT_APPROVE`
17. Administrators, authorized Project Managers and DevOps personnel may view, trigger, cancel and rerun, subject to project access and policy.
18. Administrators and DevOps personnel may perform recovery; Project Managers may not.
19. Production approval is restricted to Administrators and eligible authorized Project Managers. DevOps personnel cannot approve their own production deployments.

### Build evidence from the integrations

| Evidence | Source |
|---|---|
| Workflow/job execution identity | GitHub Actions or Jenkins |
| Build status and duration | GitHub Actions or Jenkins |
| Test execution result | CI/CD provider |
| SonarQube analysis task and quality gate | SonarQube |
| Published image repository, tag and digest | OCI registry, validated against CI/CD evidence |
| Deployment and release evidence | NeuroForge deployment and release domain |

The BuildAttempt is the common association point for these execution and artifact records.

## F. Outbound Connection Security

**Applies to:** GitHub App connections, Jenkins, SonarQube and OCI registries.

1. GitHub.com uses its supported public endpoints.
2. Jenkins, SonarQube and OCI registries may be public or private, subject to approved connection registration.
3. Administrator-approved host registration is required for private or otherwise restricted service endpoints.
4. Validate submitted hostnames and connection destinations.
5. Enforce TLS certificate verification.
6. Prevent unsafe redirects, DNS rebinding and access to unapproved destinations.
7. Validate DNS resolution and actual connection destination.
8. Do not permit arbitrary user-supplied URLs to become unrestricted server-side outbound requests.
9. Encrypt stored provider credentials.
10. Keep credentials out of Angular responses and logs.
11. Support credential rotation, revocation and connection health checks.
12. Private Jenkins and private registry connectivity must not become a general-purpose proxy subsystem.

## G. Environments, Deployments, Releases and Rollback

**Applies to:** NeuroForge shared deployment domain, GitHub Actions, Jenkins and Docker/OCI artifacts.

1. Support project-scoped environments:
   - Development.
   - Testing.
   - Staging.
   - Production.
2. Each environment has its own deployment policy, target, eligible roles, history and audit records.
3. Production deployment requires two distinct layers of protection:
   - NeuroForge authorization.
   - Provider-side deployment protection where supported.
4. Eligible approvers are Administrators and authorized Project Managers.
5. DevOps personnel cannot approve production deployment.
6. The deployment initiator cannot approve their own request.
7. Record approval identity, decision, time and relevant deployment/build identity.
8. Expired, cancelled or superseded approvals cannot authorize a deployment.
9. A deployment must identify the intended OCI image digest when a container image is deployed.
10. Compare the reported deployed digest with the intended digest.
11. Missing or mismatched digest evidence means deployment is unverified, not successful.
12. OCI image digest is the authoritative immutable artifact identity. Tags are descriptive metadata.
13. Rollback must select a previously deployed immutable digest.
14. Verify the restored digest after rollback.
15. Preserve release, deployment and rollback history.
16. A Release associates:
    - Project.
    - Pipeline.
    - Build and BuildAttempt evidence.
    - Quality-analysis evidence.
    - Container artifact identity, where applicable.
    - Deployment history.
17. Rollback must restore the actual deployment artifact, not merely change a database status.

## H. Jenkins Integration

**Applies to:** Jenkins CI/CD execution provider.

1. Jenkins is a first-class execution provider alongside GitHub Actions.
2. Support authenticated Jenkins server connections.
3. Support public and administrator-approved private Jenkins hosts.
4. Discover folders, jobs and supported job parameters.
5. Allow authorized pipeline configuration and approval.
6. Validate parameters before execution.
7. Use Jenkins-specific queue and execution identifiers.
8. Correlate queue items and executions deterministically.
9. Support provider-specific polling and webhook evidence where available.
10. Support cancellation and rerun where the selected Jenkins job and API support them.
11. Preserve Jenkins execution history and reconcile incomplete or uncertain outcomes.
12. Jenkins pipelines may execute Maven builds, tests, SonarQube analysis, Docker image builds, registry publication and deployment operations.
13. NeuroForge must not assume every Jenkins job supports every operation. Capability discovery and validation are required.

## I. SonarQube Integration

**Applies to:** SonarQube Server quality-analysis platform.

### I.1 Responsibility and execution boundary

1. SonarQube is a separate quality-analysis integration, not a CI/CD execution provider.
2. Jenkins or GitHub Actions executes the SonarQube scanner as part of a pipeline.
3. SonarQube performs analysis and supplies analysis results and quality-gate evidence.
4. NeuroForge manages the connection, project association, analysis tracking and quality evidence.
5. The initial M3 scope supports SonarQube Server. SonarQube Cloud is excluded.

### I.2 Connection and authentication

1. Support authenticated SonarQube server connections.
2. Connection registration and administrative approval must follow NeuroForge's connection security model.
3. Store SonarQube tokens securely on the server side.
4. Never expose tokens to Angular or include them in logs.
5. Support token rotation, revocation and connection health checks.
6. Validate approved endpoints, TLS certificates, DNS resolution and connection destinations.
7. Use the least privilege supported by the SonarQube instance and required operations.

### I.3 Project discovery and association

1. Discover accessible SonarQube projects.
2. Provide a verified manual association fallback where automatic discovery is unavailable.
3. Associate a SonarQube project with the appropriate NeuroForge project and external repository.
4. Allow the relevant pipeline/application scope to reference the associated SonarQube project.
5. Prevent an unauthorized user from associating an unrelated SonarQube project.
6. Preserve project identity and connection history.

### I.4 Analysis execution and tracking

1. Jenkins or GitHub Actions runs the scanner.
2. The execution provider supplies the relevant analysis evidence and identifiers.
3. NeuroForge records the analysis request and associates it with the exact BuildAttempt.
4. Retrieve the SonarQube analysis task identity and task status.
5. Track pending, completed, failed, errored and unknown analysis outcomes.
6. Do not infer analysis success merely because the scanner command was started.
7. Preserve analysis history and associate completed evidence with relevant releases.

### I.5 Quality-gate and metrics management

Track the quality-gate result separately from the CI/CD build result.

Supported result states:

- `PASSED`
- `FAILED`
- `ERROR`
- `UNKNOWN`

The analysis lifecycle may use:

`NOT_STARTED → PENDING → COMPLETED`

The final quality-gate result is stored separately.

Where available, retrieve and display:

- Bugs.
- Vulnerabilities.
- Code smells.
- Maintainability-related metrics.
- Other relevant SonarQube measures.
- Quality-gate status.

1. Support a configurable quality-gate policy per pipeline.
2. A failed quality gate may block progression or deployment when the approved pipeline policy requires it.
3. A quality-gate failure must never be silently represented as a successful quality result.
4. Distinguish analysis failure, quality-gate failure, unavailable results and incomplete analysis.
5. Preserve quality evidence with the relevant BuildAttempt and Release.

## J. Database and Migration Strategy

**Applies to:** NeuroForge shared platform and all four integration domains.

1. Inspect actual Flyway migration history in every relevant environment before implementation or migration.
2. Determine whether any existing M3 migration has been applied in a shared or persistent environment.
3. Correct unapplied M3 migrations before release where possible.
4. If an M3 migration has already been applied in a shared environment, use a forward migration rather than rewriting applied history.
5. V1–V8 remain unchanged.
6. Do not alter M1/M2 database history or behavior.
7. M3 sample data is not production data.
8. M3 begins with clean integration registration; no automatic PAT conversion or sample-data conversion.
9. Database design must preserve provider-specific identities and the distinct lifecycles of builds, attempts, analyses, artifacts, deployments and releases.
10. Do not assume a migration has or has not been applied without inspecting the database.

## K. Docker and Container Image Integration

**Applies to:** Docker Hub and private OCI-compatible registries.

### K.1 Responsibility and execution boundary

1. Docker is a container artifact integration, not a CI/CD execution provider.
2. GitHub Actions or Jenkins performs image build and publication.
3. Docker Hub or another supported OCI-compatible registry stores the resulting image.
4. NeuroForge discovers, tracks and manages image metadata and artifact identity.
5. NeuroForge associates images with the BuildAttempt that produced them.
6. NeuroForge uses verified image digests for deployment and rollback.
7. Docker Engine container lifecycle management is outside current M3 platform scope. NeuroForge does not directly create, start, stop or remove arbitrary Docker containers.

### K.2 Registry support and connections

1. Support Docker Hub.
2. Support private OCI-compatible registries through administrator-approved connection registration.
3. Store registry credentials securely and server-side.
4. Use read-only registry credentials for discovery and verification by default.
5. Image-publishing credentials belong in the CI/CD provider's secure credential store.
6. Support credential rotation, revocation and connection health checks.
7. Validate approved registry endpoints, TLS, DNS and outbound destinations.
8. Do not expose credentials to Angular or logs.

### K.3 Repository and image discovery

1. Discover accessible image repositories.
2. Support verified manual repository association where automatic discovery is unavailable.
3. Discover image tags and available image manifests.
4. Associate registry repositories with the appropriate NeuroForge project and pipeline.
5. Preserve registry identity and repository history.
6. A repository association must be authorized and auditable.

### K.4 Image metadata

Where the registry exposes the information, track:

- Registry identity and endpoint.
- Image repository/name.
- Tag.
- Immutable digest.
- Manifest and media type.
- Image size.
- Operating-system and architecture information.
- Creation or publication time, where available.
- Relevant labels and metadata.
- Producing BuildAttempt.
- Associated NeuroForge project and pipeline.

Unavailable metadata must be represented as unavailable, not fabricated.

### K.5 Build and publication association

1. GitHub Actions or Jenkins builds and publishes the image.
2. The pipeline must provide sufficient evidence to associate the published image with the correct BuildAttempt.
3. NeuroForge validates registry identity, repository identity and digest.
4. Do not associate images using tag or timestamp alone.
5. Preserve image publication evidence, including the producing execution and artifact digest.
6. Failed or incomplete publication must not be represented as a successfully published artifact.

### K.6 Artifact identity and lifecycle

1. OCI digest is the authoritative immutable image identity.
2. Tags are mutable references and descriptive metadata.
3. `latest` must never be treated as an immutable release identity.
4. Track image discovery, publication, association and availability.
5. A missing or inaccessible image must be marked unavailable or unverified.
6. Verify that a reported digest exists in the expected registry before accepting it as a deployable artifact.
7. Preserve previous image identities even if tags are moved or deleted.

### K.7 Deployment and rollback

1. Deployment configuration must reference a specific image digest.
2. The deployment process must report the actual deployed digest.
3. NeuroForge compares the intended digest with the reported deployed digest.
4. A missing or mismatched digest means deployment is unverified.
5. Rollback selects a previously deployed immutable digest.
6. Verify the restored digest after rollback.
7. Preserve image, deployment, release and rollback relationships.

### K.8 Image scanning boundary

Image vulnerability scanning is not a mandatory M3 requirement. It may be considered as a future extension.

M3 must not imply that an image has passed a security scan unless a real scanning integration has supplied verified evidence.

---

# 3. Approved Domain Boundaries

The following domain boundaries are approved as the conceptual model. They do not prescribe final Java class names or database table names.

| Domain concept | Responsibility | Related integration |
|---|---|---|
| Project | Company A engineering project | NeuroForge |
| Employee Responsibility | Project and integration ownership | NeuroForge |
| Provider Connection | External service connection and credentials | Shared integration layer |
| GitHub App | GitHub authorization and installation | GitHub.com |
| GitHub Installation | Installed application identity and access | GitHub.com |
| Repository Integration | External repository identity and lifecycle | GitHub.com |
| Pipeline Configuration | Workflow/job, branch, parameters and policies | GitHub Actions / Jenkins |
| Build | Logical build record | NeuroForge |
| BuildAttempt | Individual provider execution attempt | GitHub Actions / Jenkins |
| WebhookEvent | Validated provider event and delivery history | GitHub Actions / Jenkins |
| Quality Project Association | SonarQube project mapped to NeuroForge | SonarQube |
| Quality Analysis | Analysis task, result and quality-gate evidence | SonarQube |
| Container Registry Connection | Registry identity and authentication | Docker Hub / OCI |
| Container Image Repository | Registry repository association | Docker Hub / OCI |
| Container Image | Image metadata and manifest identity | Docker Hub / OCI |
| Image Artifact Identity | Immutable OCI digest and related tags | Docker Hub / OCI |
| Environment | Project deployment target and policy | NeuroForge |
| Deployment | Actual deployment and verification evidence | CI/CD provider / Docker artifact |
| Release | Build, quality, artifact and deployment association | NeuroForge |
| Rollback | Restoration to a previous verified artifact | Docker artifact / deployment |

## 3.1 Integration ownership map

| Capability | GitHub Actions | Jenkins | SonarQube | Docker / OCI | NeuroForge |
|---|---|---|---|---|---|
| Repository authorization | GitHub App | Not applicable | Not applicable | Not applicable | Manages authorization |
| Workflow/job execution | Executes | Executes | Not applicable | Not applicable | Orchestrates and tracks |
| Build/test execution | Executes | Executes | Not applicable | Not applicable | Tracks evidence |
| Code-quality analysis | Invokes scanner | Invokes scanner | Performs analysis | Not applicable | Tracks results |
| Quality gate | Reports pipeline result | Reports pipeline result | Evaluates gate | Not applicable | Enforces configured policy |
| Image build | Executes | Executes | Not applicable | Stores resulting image | Tracks artifact |
| Image publication | Executes | Executes | Not applicable | Stores image | Tracks publication evidence |
| Image discovery | Not applicable | Not applicable | Not applicable | Supplies registry metadata | Manages discovery |
| Image digest verification | Supplies build evidence | Supplies build evidence | Not applicable | Supplies manifest/digest | Verifies association |
| Deployment | Can execute | Can execute | Not applicable | Supplies image artifact | Tracks and verifies |
| Rollback | Can execute | Can execute | Not applicable | Supplies previous image | Manages and verifies |

---

# 4. Current-System Feasibility Assessment

**Assessment:** FEASIBLE WITH SIGNIFICANT ARCHITECTURAL REWORK.

The existing technology stack is adequate for the M3 scope.

Existing foundations identified during current-system analysis include:

- Provider adapter foundations.
- Encrypted provider credential storage.
- Webhook persistence and signature validation foundations.
- Scheduled polling and reconciliation foundations.
- Project-scoped permissions.
- Partial deployment, release and rollback foundations.

The following gaps require implementation or verification:

| Area | Required work |
|---|---|
| Project ownership | Formal repository responsibility and registration authorization |
| GitHub App | Installation authorization, approval and repository discovery |
| Repository | Immutable identity, rename/transfer and revocation handling |
| Pipeline | Branch/workflow/job discovery, input validation and revision approval |
| GitHub Actions | Reliable dispatch and execution correlation |
| Jenkins | Queue/execution correlation, discovery and recovery |
| Build tracking | Separate Build and BuildAttempt model |
| Webhooks | Complete lifecycle validation, idempotency and reconciliation |
| Recovery | Deterministic recovery for uncertain dispatch outcomes |
| SonarQube | Connection management, project association, analysis tracking and quality-gate results |
| Docker/OCI | Registry connections, repository/image discovery, metadata and digest verification |
| Deployment | Exact production approval reservation and verification |
| Rollback | Real restoration and digest verification |
| Security | Private Jenkins/registry host validation and outbound SSRF protection |
| Database | Verified migration history and additive M3 schema |

Existing implementation foundations must be inspected before replacement. Their presence does not establish that the requirements above are complete or production-ready.

---

# 5. Implementation Sequence

Implementation must follow the dependency order below. The sequence is a proposed engineering plan, not authorization to begin implementation.

| Stage | Scope | Primary integrations |
|---|---|---|
| 1 | Current-system audit, migration-state inspection and domain design | NeuroForge |
| 2 | Project ownership, permissions and provider connection foundations | NeuroForge |
| 3 | GitHub App authorization and repository discovery | GitHub.com |
| 4 | Jenkins connection and job discovery | Jenkins |
| 5 | Pipeline configuration, validation and approval | GitHub Actions / Jenkins |
| 6 | BuildAttempt, execution correlation and recovery | GitHub Actions / Jenkins |
| 7 | Webhook processing and reconciliation | GitHub Actions / Jenkins |
| 8 | SonarQube connection, project mapping and analysis lifecycle | SonarQube |
| 9 | Docker registry connection, image discovery and metadata | Docker / OCI |
| 10 | Image publication association and digest verification | GitHub Actions / Jenkins / Docker |
| 11 | Environments, deployments and production approval | NeuroForge / CI/CD / Docker |
| 12 | Releases and real rollback verification | NeuroForge / Docker |
| 13 | Dashboard, audit history and end-to-end verification | All integrations |

The implementation may be reorganized if repository evidence demonstrates a necessary dependency change. Any such change must be documented and reviewed.

---

# 6. Security Requirements

All integrations must follow a consistent security baseline.

1. Provider credentials remain server-side.
2. Encrypt credentials at rest.
3. Never expose private keys, tokens or passwords to Angular.
4. Avoid logging secrets, authorization headers or sensitive provider responses.
5. Enforce role-based and project-scoped authorization.
6. Validate every inbound webhook.
7. Deduplicate provider event deliveries.
8. Validate outbound destinations and prevent SSRF.
9. Enforce TLS certificate verification.
10. Restrict private service access to administrator-approved hosts.
11. Support credential rotation and revocation.
12. Preserve auditable records of integration changes and privileged actions.
13. Revalidate permissions at execution time, not only during configuration.
14. Validate artifact identity before deployment and rollback.
15. Distinguish unavailable, pending, failed, unknown and successful outcomes.

Integration-specific controls:

| Integration | Critical security controls |
|---|---|
| GitHub App / Actions | Least-privilege App permissions, short-lived installation tokens, validated callbacks and webhook signatures |
| Jenkins | Approved server URL, secure credentials, TLS, safe redirects and deterministic job identity |
| SonarQube | Restricted tokens, approved server endpoints and protected analysis evidence |
| Docker / OCI | Restricted registry credentials, approved endpoints, digest verification and secure publication credentials |

---

# 7. Functional Acceptance Criteria

The M3 milestone must demonstrate real integration behavior rather than dashboard-only representations.

## 7.1 GitHub Actions

- Authorize GitHub through the GitHub App.
- Discover accessible repositories.
- Register a repository against an authorized NeuroForge project.
- Discover and configure a supported workflow.
- Trigger an approved workflow.
- Track the actual provider execution ID and status.
- Reconcile execution status and preserve attempt history.

## 7.2 Jenkins

- Register an authenticated Jenkins connection.
- Discover accessible folders and jobs.
- Configure an authorized pipeline.
- Trigger an actual Jenkins job.
- Correlate queue and execution identities.
- Track actual job status and preserve attempt history.
- Demonstrate supported cancellation or rerun behavior.

## 7.3 SonarQube

- Register an authenticated SonarQube Server connection.
- Discover and associate a SonarQube project.
- Execute analysis through GitHub Actions or Jenkins.
- Retrieve actual analysis task status.
- Retrieve actual quality-gate status.
- Associate the result with the correct BuildAttempt.
- Display available quality metrics and preserve analysis history.
- Demonstrate configured quality-gate behavior.

## 7.4 Docker / OCI

- Register Docker Hub or an approved private OCI-compatible registry.
- Discover an accessible image repository.
- Build and publish an image through GitHub Actions or Jenkins.
- Discover the published image and its metadata.
- Capture and verify the immutable image digest.
- Associate the image with the correct BuildAttempt.
- Select an image by digest for deployment.
- Verify the actual deployed digest.
- Demonstrate rollback to a previously deployed digest and verify the restored artifact.

## 7.5 Shared NeuroForge operations

- Enforce project-scoped permissions.
- Preserve integration, build, analysis, artifact, deployment and release history.
- Show actual execution and artifact evidence.
- Distinguish failed, pending, unknown and unavailable states.
- Display dashboard metrics derived from persisted records.
- Demonstrate an end-to-end workflow across the supported integrations.

---

# 8. Project Constraints and Implementation Governance

## 8.1 Compatibility

1. Preserve M1 and M2 functionality.
2. Existing M1/M2 backend files and Flyway migrations V1–V8 remain frozen.
3. No existing dependency or `pom.xml` changes under the current project constraints.
4. Prefer additive M3 implementation where feasible.
5. Any required change to a frozen file requires explicit authorization.
6. Do not silently change authentication, authorization, logging, database or business behavior in M1/M2.

## 8.2 Implementation workflow

1. Codex is used for read-only investigation, architecture analysis and review.
2. Antigravity is used for implementation only after the architecture and implementation specification are accepted.
3. Existing modified and untracked M3 work must be preserved and reviewed before replacement or reuse.
4. No implementation agent may commit or push without human review and explicit authorization.
5. No pipeline may be triggered without explicit authorization.
6. No deployment, rollback or database mutation may be performed without explicit authorization.
7. Implementation must be reviewed between stages.
8. Record architectural decisions, test evidence, unresolved gaps and deviations.
9. Do not interpret this ADR as authorization to execute integrations or modify the repository.

---

# 9. Approval Status and Next Deliverables

**Current decision status:** Architecture baseline consolidated, pending final technical review.

This ADR defines the intended architecture and functional scope. It does not authorize implementation.

The next deliverables are:

1. Final ADR review and approval.
2. Repository-specific Engineering Implementation Specification.
3. Integration-by-integration implementation plan.
4. Database and migration impact assessment.
5. Security and permission verification plan.
6. Acceptance test plan.
7. Human approval before implementation begins.

**Final architectural position:**

NeuroForge Nexus M3 will integrate GitHub Actions and Jenkins as its two CI/CD execution providers, SonarQube Server as its code-quality platform, and Docker/OCI registries as its container artifact management layer.

The four integrations remain distinct, while NeuroForge provides the shared project ownership, authorization, execution tracking, artifact association, deployment, release, rollback and audit capabilities.

## 10. Implementation review

Reviewed against the M3 working tree on 24 December 2026. This addendum records differences without changing the decisions or granting approval. The [traceability matrix](M3_VERIFICATION_AND_TRACEABILITY.md) separates source evidence from runtime observations.

| Decision | Status and material difference from the baseline |
|---|---|
| A · Ownership | **IMPLEMENTED** for registration. `CicdAccessService` and `GitHubIntegrationService.registerRepository` distinguish project access, registrant and responsible employee. Contributor rows alone confer no project access. |
| B · GitHub App | **PARTIALLY IMPLEMENTED**. The callback locks state and accepts the initiating account or an administrator. Remote lookup is conditional. Approval writes `ACTIVE` directly. A matching browser session and a separately persisted `APPROVED` phase are not required. |
| C · Repository identity | **PARTIALLY IMPLEMENTED**. V15 enforces the provider and external ID pair. The registration service accepts submitted metadata and an optional installation. Reconciliation by ID is explicit. |
| D · Pipeline | **PARTIALLY IMPLEMENTED**. Revisions and administrative approval exist. The dashboard takes manual branch and workflow inputs. Required parameter checks fall short of provider schema and dispatch capability validation. |
| E · Execution | **PARTIALLY IMPLEMENTED**. `BuildExecutionService` separates attempts and implements evidence-based GitHub discovery. A flush precedes dispatch within the same transaction. Cancellation and operator recovery can change local state without provider confirmation. |
| F · Outbound access | **PARTIALLY IMPLEMENTED**. `OutboundConnectionGuard` checks a URL and DNS before connecting. It does not bind the socket to the checked address. Approval flags and plain HTTP require particular care. |
| G · Delivery | **PARTIALLY IMPLEMENTED** for policy, decisions and reports. **NOT IMPLEMENTED** for external deployment and restoration in `DeploymentAndReleaseService`. Provider protection is caller-asserted. A null expected digest can produce success, contrary to G.11 and K.7. |
| H · Jenkins | **PARTIALLY IMPLEMENTED**. Queue and build polling exist. Job discovery depth is bounded, the UI lacks a connection selector for pipeline creation and the webhook lacks full job identity checks. Live operation is **UNVERIFIED**. |
| I · SonarQube | **PARTIALLY IMPLEMENTED**. A supplied task can be polled. Neither delivery definition submits its task ID to Nexus. Project-level metrics and fallback gate queries can describe different analysis evidence. |
| J · Persistence | **IMPLEMENTED** as additive migrations. V9–V14 retain the historical model and V15 creates the separate current model. V11 is an applied empty migration. V1–V8 and M1/M2 behaviour remain frozen. |
| K · OCI | **PARTIALLY IMPLEMENTED**. Registry discovery and optional digest checks exist. Producer attribution is optional, and the supplied pipelines omit digest reporting. Real restoration and independent target observation remain open. Scanning remains an optional future extension. |

### Decisions still requiring review

- Decide how to obtain trustworthy provider protection and runtime artifact observations before treating the delivery criteria in section 7 as satisfied.
- Define the required link between a pipeline revision, an attempt, its analysis task and its published image. Current project checks alone cannot establish that chain.
- Review the [security boundaries](M3_SECURITY_AND_SETUP.md) and [provider contracts](M3_INTEGRATIONS_AND_API.md) before accepting private connectivity or multi-provider operation.

**End of Architecture Decision Record.**
