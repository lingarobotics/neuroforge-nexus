

# M3 Frontend Operations

M3 provides three Angular workspaces: `/cicd`, `/code-analysis`, and `/containers`. This guide distinguishes operations rendered by templates from methods available only in component code or through the [REST API](M3_INTEGRATIONS_AND_API.md).

Frontend navigation and route guards do not replace backend authorization. A visible control does not guarantee that the current actor is authorized to complete the operation.

| Route | Main responsibility | Main implementation |
|---|---|---|
| `/cicd` | CI/CD integrations, pipeline and build operations, delivery records | [CI/CD dashboard template](../../../frontend/src/app/features/cicd/cicd-dashboard/cicd-dashboard.component.html) |
| `/code-analysis` | Independent SonarQube analysis, run history, reports and measures | [Code-analysis template](../../../frontend/src/app/features/code-analysis/code-analysis.component.html) |
| `/containers` | Docker Engine, observability, OCI registry inventory and project artifacts | [Container-management template](../../../frontend/src/app/features/containers/container-management.component.html) |

Use the feature guides for [GitHub Actions](github-actions/GITHUB_ACTIONS_INTEGRATION.md), [Jenkins](jenkins/JENKINS_INTEGRATION.md), [SonarQube](sonarqube/SONARQUBE_INTEGRATION.md), [Docker Engine](docker/engine/DOCKER_ENGINE_VERIFICATION.md), and [OCI registry inventory](docker/registry/OCI_REGISTRY.md).

## What each tab provides

| Tab | Visible operations | Limits in the current template |
|---|---|---|
| Overview | Enabled and total pipelines, builds, success rate, average duration, active and unknown outcomes, image and release/rollback counts, provider breakdowns and quality-gate summaries. | These are stored project summaries. Reruns remain grouped under one logical build. |
| Connections & GitHub App | Health checks, administrator registration and connection approval, App installation, installation approval/disconnect, and accessible repository browsing. | No credential rotation or connection revocation control. Installation disconnect is a separate action. The installation button can appear for an actor whom the server will deny. |
| Repositories & Pipelines | Reconcile repository metadata, open GitHub discovery, create a pipeline, approve, toggle and run pipelines. | No workflow or branch picker, pipeline edit/history view, parameter editor or Jenkins connection selector. |
| Builds & Attempts | Inspect attempts, rerun, reconcile, cancel queued or running work, and record success or failure for unknown outcomes where authorized. | No stage view. The service checks whether a rerun is allowed even when its button is visible. |
| SonarQube & Docker OCI | View recorded analyses, refresh an analysis, and inspect image tags, abbreviated digests and verification flags. | Association and image-discovery methods exist in TypeScript without corresponding controls here. No Compute Engine task or publication submission form. |
| Environments, Releases & Rollback | View environments, deployments, release and rollback histories, and decide eligible pending approvals. | No environment editor, initiation forms or verification controls. Approval records a decision; it does not start a provider job. |

### From installation to first build

1. **Register a GitHub App connection.** An administrator supplies the App ID and private key through the designated input fields over a trusted connection. The component starts with the auth-type label `BASIC_API_TOKEN` and has no auth-type selector. The backend chooses GitHub authentication based on provider type. After successful registration, the component clears both secret fields.

2. **Initiate and approve installation.** An eligible operator initiates installation. After the return flow described below, an administrator approves the installation. The operator can then browse an active installation and select a repository. The confirmation form uses active target projects and active Administrators or Project Managers from the employee directory.

3. **Refresh registered repositories.** `refreshKnownRegisteredRepositories` combines accessible project listings. Failed lookups can be omitted, and inaccessible projects are outside that view. A duplicate can still produce a server conflict. The database enforces the provider and external ID pair across projects.

4. **Create a pipeline.** Enter the repository, pipeline name, provider, workflow or job identifier, branch and gate policy. The form starts with `BLOCK_ON_FAIL`, while the service default for an omitted policy is `WARN_ONLY`. The form initializes `providerConnectionId` to `null`. Selecting Jenkins alone cannot satisfy the server's required Jenkins connection. Use the pipeline API for configurations beyond these controls.

5. **Approve and run.** Administrator approval requests immediate enablement. The **Run** action calls `triggerBuild(pipelineId)` using the configured branch. The button supplies no branch override or custom input map. Missing required inputs can prevent dispatch.

6. **Inspect build attempts.** Under **Builds & Attempts**, select **Attempts** on the desired row. The row shows `buildNumber` within the pipeline. The detail heading uses `selectedBuildId`, which is the database ID. The attempt number and GitHub run ID are separate identifiers. A build numbered `1` can therefore open a detail heading numbered `10` and show attempt `4`.

## GitHub App return through login

The GitHub setup return targets an Angular route. The authenticated REST callback is a subsequent POST request. Keycloak has its own login return flow.

1. `initiateGitHubInstall` saves pending state in `nf_github_install_state` and navigates to the supplied installation URL. The component later reads `installation_id`, `setup_action`, `state`, `error` and `error_description` from the route snapshot.

2. [app.routes.ts](../../../frontend/src/app/app.routes.ts) lazy-loads the page with `canActivate: [authGuard, roleGuard(...)]`. Previously, a role check during route matching could redirect before callback storage. The [authentication guard](../../../frontend/src/app/core/guards/auth.guard.ts) now receives the target URL. When signed out, it attempts to save a `/cicd`-prefixed target containing `installation_id`, `setup_action`, `state` or `error` under `neuroforge.postLoginRedirect` in session storage, then redirects to `/login`.

3. `KeycloakService.login` defaults its return URI to the origin's `/login`. When authenticated, [LoginComponent](../../../frontend/src/app/features/authentication/login/login.component.ts) consumes and removes the saved URL. It accepts the local `/cicd` prefix and otherwise falls back to `/dashboard`. A plain signed-out visit to `/cicd` does not save a callback. Storage restrictions or a different browser tab can prevent restoration.

4. [roleGuard](../../../frontend/src/app/core/guards/role.guard.ts) permits `ADMIN`, `PROJECT_MANAGER`, `DEVELOPER`, `TESTER` or `DEVOPS_ENGINEER`. A signed-in user without an allowed role is redirected to `/unauthorized`. The backend independently checks the actor on protected operations.

5. `handleGitHubCallbackParams` selects the Connections tab. An error, cancellation, missing state, invalid positive integer ID or conflicting pending state stops submission. Missing browser state alone does not block the call. The server checks its own stored state and actor.

6. The component sends `stateToken`, `installationId` and `setupAction` to `POST /api/v1/cicd/github/installations/callback`. An in-flight flag and a session marker keyed by state and installation ID suppress repeated submissions. On success, the component marks completion, clears pending state and refreshes connection data. It removes callback query parameters using `replaceUrl` on success and handled failure paths.

The browser regression tests simulate a restored authenticated session. A live Keycloak and GitHub round trip remains a separate verification step.

## What the Angular types expose

The Java `CicdModels.PipelineDto` includes `inputSchema` and `defaultParameters`. The frontend `PipelineDto` and pipeline-creation form omit both. A pipeline can therefore require inputs that the dashboard cannot supply.

`CicdApiService.triggerBuild` accepts an optional branch override, while the backend additionally accepts an `inputParameters` map. Pipeline details and revision history are API-only in this workspace.

`BuildAttemptDto` distinguishes the local attempt number from `githubRunAttempt`. The template shows the GitHub run ID or Jenkins queue/build identifiers, dispatch and execution states, correlation UUID and duration. It does not display every field returned by the DTO.

The analysis table displays bugs, vulnerabilities and code smells alongside lifecycle and gate information. The image row truncates the digest to 24 characters. Use the full API value when comparing artifact identity.

## Refresh, failures and consequential actions

- `ngOnInit` loads accessible M2 projects, global connections and installations. Eligible registrants also load `/employees/directory`. The first available project is selected automatically. Switching projects clears the selected build and attempts.

- `refreshProjectData` issues independent calls for the dashboard, repositories, pipelines, builds, quality, artifacts, environments and delivery history. **Reading environments can create the four defaults** when a project has none. The dashboard request controls the loading indicator. Several list subscriptions have no local error handler, so old results can remain visible. The component does not cancel all earlier requests when switching projects. A separate `rerunningBuildIds` set disables duplicate rerun requests for the same build until the call completes or fails.

- `setTab` clears messages but does not start live polling. Backend reconciliation runs independently. **Reconcile** refreshes project data and the selected attempt list on success. `showDispatchResult` distinguishes accepted dispatch, pending GitHub identity and unconfirmed dispatch. A successful HTTP response alone does not establish a successful build.

- **Recover OK** and **Recover Fail** submit an operator decision. Cancelling the note prompt substitutes a default note in the current code. Treat the button itself as consequential. For production approval, the browser asks the operator to confirm provider protection. The server receives a boolean. Non-production decisions send `true` for this field. A visible approval button can still result in a permission denial.

- [CicdApiService](../../../frontend/src/app/core/services/cicd-api.service.ts) uses [cicd.model.ts](../../../frontend/src/app/shared/models/cicd.model.ts) and `ApiClientService`. Responses use `data`. Action errors often use `err.error.message`, with a fallback. Token-refresh failure or a `401` clears local authentication and navigates to login through the shared interceptors. This error path does not itself save a callback URL.

## `/code-analysis`: standalone SonarQube runs and reports

The [Code Analysis page](../../../frontend/src/app/features/code-analysis/code-analysis.component.html) lets an authorized operator select a source repository, an active SonarQube association and an approved analysis-only pipeline.

The backend requires those records to match the same project, repository, association and branch, and rejects custom commands. A standalone run is dispatched through the configured execution provider. It is not a direct browser-to-SonarQube scanner invocation, and it does not publish an image or deploy the application.

The page lists run status and correlation identifiers, including execution-attempt and Compute Engine task IDs when available. Completed runs expose a report with gate, issues, files, lines, hotspots and history sections.

`GATE` is read by the completed analysis ID. Other sections are queried from current project data and may change after the run. File-line results are limited to 200 source lines per page, and the backend verifies that the file belongs to the project before requesting source details. Report responses intentionally omit source text and author details. See [SonarQube analysis reports](sonarqube/SONARQUBE_ANALYSIS_REPORTS.md).

The [CodeAnalysisApiService](../../../frontend/src/app/core/services/code-analysis-api.service.ts) calls:

| Operation | API path |
|---|---|
| Run history and submission | `/api/v1/code-analysis/projects/{projectId}/runs` |
| Report sections | `/runs/{runId}/report/{section}` |
| Current project measures | `/associations/{associationId}/measures` |

The route guard allows the M3 roles. Project members can read their accessible run history. Starting an analysis requires pipeline-configuration authority: Administrator, Project Manager or DevOps Engineer. Provider settings are rendered for Administrators.

This UI and API policy is separate from the six-tab `/cicd` dashboard.

## `/containers`: Engine observations and OCI inventory

The [Container Management page](../../../frontend/src/app/features/containers/container-management.component.html) has three operational areas.

### Docker Engine and observability

Rendered only for Administrators, this area registers HTTPS origins with a CA, client certificate and key. It supports approval, health checks, read-only container and image inspection, monitoring toggles, on-demand collection, metrics and image provenance.

The backend accepts only active, approved `REMOTE_TLS` connections. Docker commands that mutate Engine state are not part of this interface.

The optional Windows named-pipe gateway is a separately configured service. See [Docker Engine verification](docker/engine/DOCKER_ENGINE_VERIFICATION.md) and [Docker observability architecture](docker/architecture/DOCKER_OBSERVABILITY_ARCHITECTURE.md).

### OCI registry inventory

The inventory component is rendered only for Administrators. It registers and manages registry credentials, probes endpoints, discovers repositories and tags, inspects immutable manifests, and reconciles registry observations with local images.

Registry interaction is read-only. Its repository, tag, manifest and match pages are paginated.

### Project artifacts

This area displays project registry associations, discovered artifacts, CI publication records and eligible image pipelines.

Project Managers and DevOps Engineers see operator controls, but backend authorization remains authoritative. A visible action can still receive `403 Forbidden`.

The `/containers` route guard admits the same broad M3 role set as `/cicd`; individual sections and API operations enforce narrower permissions.

The historical M3 publication flow is separate from current read-only registry discovery. See [M3 registry publication](docker/registry/M3_REGISTRY_PUBLICATION.md) and [OCI registry inventory](docker/registry/OCI_REGISTRY.md).

## Coverage and API-only operations

The earlier `/cicd` route-count summary predates the `/code-analysis` and `/containers` workspaces. It is not a current M3 API inventory.

Each workspace exposes only a subset of its backend contract. For example, deployment verification and rollback verification remain API operations rather than dashboard controls. Docker lifecycle events are not displayed as a raw event stream.

Consult the [API inventory](M3_INTEGRATIONS_AND_API.md) and the corresponding feature guides before assuming an operation is user-visible.

The CI/CD dashboard, standalone analysis page and container workspace are implemented as separate views. Their provider calls, evidence handoffs and operational behavior must still be verified independently.

