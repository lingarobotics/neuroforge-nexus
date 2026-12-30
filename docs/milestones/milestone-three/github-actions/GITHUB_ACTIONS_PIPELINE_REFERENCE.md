# GitHub Actions Pipeline Reference

This guide documents the checked-in GitHub Actions workflow behavior relevant to M3 and the execution identity contract used by NeuroForge to correlate `BuildAttempt` records with GitHub Actions workflow runs.

The shared [REST route inventory and request contracts](../M3_INTEGRATIONS_AND_API.md) remain authoritative for API paths and JSON fields. See also the [GitHub App and Actions Integration Guide](GITHUB_ACTIONS_INTEGRATION.md) and the [M3 Implementation Overview](../M3_IMPLEMENTATION_OVERVIEW.md).

## 1. Checked-in Workflows

The following workflow files define the GitHub Actions behavior currently present in the repository.

| Workflow | Configured behavior | Limits and verification boundary |
|---|---|---|
| [`neuroforge-ci.yml`](../../../../.github/workflows/neuroforge-ci.yml) | Push, pull-request, and manual triggers; optional correlation UUID in the run name; Java 25 Maven verification and report upload; Node 22 Angular build; optional SonarQube job; Compose validation and Keycloak build. | Same-ref concurrency can cancel earlier runs. Angular tests and backend image publishing are absent. |
| [`neuroforge-m3-cicd.yml`](../../../../.github/workflows/neuroforge-m3-cicd.yml) | Manual dispatch requires the NeuroForge correlation UUID; Maven tests; conditional SonarQube scanner; conditional image push tagged with the Git SHA and carrying the `org.neuroforge.correlation_uuid` label. | The scanner condition references a secret directly. Workflow acceptance and image publishing are **UNVERIFIED**. No registry login step is configured. The environment input does not select or execute a deployment. |

These definitions establish configured workflow behavior only. Their presence in the repository does not prove that GitHub accepted a dispatch, executed a workflow, or completed an image publication in a particular environment.

The [Verification and Traceability Matrix](../M3_VERIFICATION_AND_TRACEABILITY.md) distinguishes checked-in configuration from observed provider outcomes.

## 2. BuildAttempt Correlation Contract

NeuroForge uses a correlation UUID to associate a `BuildAttempt` with its GitHub Actions workflow run.

For a workflow that accepts the correlation input, the run name can expose the UUID. This provides an additional discovery mechanism when the dispatch response does not return a workflow run ID.

### 2.1 Workflow input and run name

The following is the correlation contract expected by NeuroForge. It can be incorporated into a workflow without replacing its other triggers or jobs.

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

The UUID input is optional in this example. The `neuroforge-m3-cicd.yml` workflow separately requires it for manual dispatch.

### 2.2 Dispatch request

`GitHubApiClient` accepts a workflow identifier in any of these forms:

- Workflow filename.
- `.github/workflows/` path.
- Numeric workflow ID.

The dispatch request sends:

- `ref`: the requested Git reference.
- `inputs.neuroforge_correlation_uuid`: the NeuroForge `BuildAttempt` correlation UUID.
- Top-level `return_run_details: true`.

A positive, unclaimed `workflow_run_id` returned by GitHub can be bound to the attempt immediately.

If GitHub accepts the dispatch but does not return a run ID, the attempt retains a pending provider identifier and can be reconciled later.

A workflow that does not accept the correlation UUID input may reject the dispatch request. The workflow definition and dispatch contract must therefore remain compatible.

## 3. Workflow Run Reconciliation

When an attempt has no provider run ID, `BuildExecutionService.reconcileGitHubAttempt` searches GitHub Actions dispatches for the configured workflow and build branch.

The search begins five minutes before the `BuildAttempt` creation time.

The implementation refuses to proceed when:

- The dispatch listing is incomplete.
- The search exceeds 1,000 results.

These safeguards prevent the service from binding an attempt using a partial or excessively broad candidate set.

### 3.1 Candidate matching

`GitHubWorkflowRun.matches` evaluates the candidate workflow run against the expected execution identity.

Source: [`GitHubWorkflowRun.java`](../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/github/GitHubWorkflowRun.java)

Matching considers:

- Event type.
- Repository ID.
- Branch.
- Workflow ID or workflow path.

Discovery additionally requires one of the following correlation signals:

- Exact run title `NeuroForge <uuid>`.
- A matching correlation UUID in the workflow inputs.

Contradictory UUID evidence causes the candidate to be rejected.

If the attempt already has a bound provider run ID, the discovered run must match that stored ID. Reconciliation must not replace an existing binding with a different run.

### 3.2 Candidate uniqueness and provider verification

Exactly one distinct candidate is required before the service queries that run's details.

Provider detail verification requires:

- A positive workflow run ID.
- A positive `run_attempt`.
- A recognized provider status.
- No provider attempt older than the one already recorded.

The implementation also rejects a transition back to `queued` from `in_progress` within the same provider attempt.

Before updating the attempt, the service obtains an unchanged-row lock and performs a second claim check. These checks protect against concurrent reconciliation or another attempt claiming the same provider run.

## 4. Provider Status Mapping

The following table describes the GitHub Actions status and conclusion mapping into NeuroForge attempt states.

| GitHub Actions status or conclusion | NeuroForge state |
|---|---|
| Queued, waiting, requested, or pending | `QUEUED` |
| Running | `IN_PROGRESS` |
| Success | `SUCCEEDED` |
| Cancellation | `CANCELLED` |
| Failure, timeout, action required, startup failure, or stale | `FAILED` |
| Unknown conclusion | Reconciliation remains incomplete |

An unknown conclusion is not treated as a successful or failed terminal result. Reconciliation remains incomplete until the provider state can be interpreted.

## 5. Reconciliation Failure Semantics

The reconciliation operation does not dispatch a workflow. It only attempts to discover and verify an existing provider run.

| Condition | Result |
|---|---|
| Missing or ambiguous candidate | 409 |
| Contradictory provider details | 409 |
| GitHub provider run returns 404 | 409 |
| Other GitHub client failures during reconciliation | 502 |

A new workflow run name cannot retroactively provide correlation evidence for a dispatch that did not include the required UUID or otherwise lack matching evidence.

A successful dispatch response and a successfully reconciled `BuildAttempt` are therefore different outcomes:

- **Dispatch acceptance** indicates that GitHub accepted the dispatch request.
- **Provider binding** requires a verified workflow run identity.
- **Execution completion** requires a recognized provider result that can be mapped to a NeuroForge attempt state.

## 6. Related References

| Reference | Responsibility |
|---|---|
| [GitHub App and Actions Integration](GITHUB_ACTIONS_INTEGRATION.md) | App installation, authorization, repository access, and GitHub API boundaries. |
| [M3 Integrations and REST API](../M3_INTEGRATIONS_AND_API.md) | Authoritative endpoint inventory, access codes, request contracts, and response semantics. |
| [M3 Verification and Traceability](../M3_VERIFICATION_AND_TRACEABILITY.md) | Observed outcomes and verification status. |
| [M3 Implementation Overview](../M3_IMPLEMENTATION_OVERVIEW.md) | Feature-level navigation and overall execution lifecycle. |