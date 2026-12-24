# Using the M3 CI/CD dashboard

Open **CI/CD & DevOps** from the application navigation or **Open CI/CD Hub** from the dashboard. Both lead to `/cicd`. This guide distinguishes actions rendered by the [Angular template](../../../frontend/src/app/features/cicd/cicd-dashboard/cicd-dashboard.component.html) from methods present only in [component code](../../../frontend/src/app/features/cicd/cicd-dashboard/cicd-dashboard.component.ts) or the [REST API](M3_INTEGRATIONS_AND_API.md).

## What each tab provides

| Tab | Visible operations | Limits in the current template |
|---|---|---|
| Overview | Enabled/total pipelines, builds, success rate, average duration, active and unknown outcomes, image and release/rollback counts, provider and quality-gate breakdowns. | These are stored project summaries. Reruns remain under one logical build. |
| Connections & GitHub App | Health checks, administrator registration and connection approval, App installation, installation approval/disconnect and accessible repository browsing. | No credential rotation or connection revocation control. Installation disconnect is a separate action. The installation button can appear for an actor whom the server will deny. |
| Repositories & Pipelines | Reconcile repository metadata, open GitHub discovery, create a pipeline, approve, toggle and run. | No workflow or branch picker, pipeline edit/history view, parameter editor or Jenkins connection selector. |
| Builds & Attempts | Inspect attempts, rerun, reconcile, cancel queued or running work and record success or failure for unknown outcomes where authorized. | No stage view. The service checks whether a rerun is allowed even when the button is visible. |
| SonarQube & Docker OCI | View recorded analyses, refresh an analysis and inspect image tags, abbreviated digests and verification flags. | Association and image discovery methods exist in TypeScript without controls here. No CE task or publication submission form. |
| Environments, Releases & Rollback | View environments, deployments, release and rollback histories. Decide eligible pending approvals. | No environment editor, initiation forms or verification controls. Approval records a decision. It does not start a provider job. |

### From installation to first build

1. An administrator registers a GitHub App connection. Supply the App ID and private key through the designated input fields over a trusted connection. The component starts with the auth-type label `BASIC_API_TOKEN` and has no auth-type selector. The backend chooses GitHub authentication by provider type. On successful registration the component clears both secret fields.
2. An eligible operator initiates installation. After the return flow below, an administrator approves the installation. Browse an active installation and select a repository. The confirmation form uses active target projects and active administrators or project managers from the employee directory.
3. `refreshKnownRegisteredRepositories` combines accessible project listings. Failed lookups can be omitted and inaccessible projects are outside that view. A duplicate can still produce a server conflict. The database enforces the provider and external ID pair across projects.
4. Enter repository, pipeline name, provider, workflow or job identifier, branch and gate policy. The form starts with `BLOCK_ON_FAIL`. The service default for an omitted policy is `WARN_ONLY`. The form initializes `providerConnectionId` to null. Selecting Jenkins alone cannot satisfy the server’s required Jenkins connection. Use the pipeline API for configurations beyond these controls.
5. Administrator approval requests immediate enablement. **Run** calls `triggerBuild(pipelineId)` using the configured branch. This button supplies no override or custom input map. A missing required input can prevent dispatch.
6. In **Builds & Attempts**, select **Attempts** on the desired row. The row shows `buildNumber` within the pipeline. The detail heading uses `selectedBuildId`, the database ID. The attempt number and GitHub’s run ID are separate again. A build numbered 1 can therefore open a detail heading numbered 10 and show attempt 4.

## GitHub App return through login

The GitHub setup return targets the Angular route. The authenticated REST callback is a subsequent POST. Keycloak has its own login return.

1. `initiateGitHubInstall` saves the pending state in `nf_github_install_state` and navigates to the supplied installation URL. The component later reads `installation_id`, `setup_action`, `state`, `error` and `error_description` from the route snapshot.
2. [app.routes.ts](../../../frontend/src/app/app.routes.ts) lazy-loads the page with `canActivate: [authGuard, roleGuard(...)]`. Previously a role check during matching could redirect before callback storage. The [authentication guard](../../../frontend/src/app/core/guards/auth.guard.ts) now gets the target URL. When signed out, it attempts to save a `/cicd`-prefixed target containing `installation_id`, `setup_action`, `state` or `error` under `neuroforge.postLoginRedirect` in session storage, then redirects to `/login`.
3. `KeycloakService.login` defaults its return URI to the origin’s `/login`. When authenticated, [LoginComponent](../../../frontend/src/app/features/authentication/login/login.component.ts) consumes and removes the saved URL. It accepts the local `/cicd` prefix and otherwise falls back to `/dashboard`. A plain signed-out visit to `/cicd` does not save a callback. Storage restrictions or a different browser tab can prevent restoration.
4. [roleGuard](../../../frontend/src/app/core/guards/role.guard.ts) permits `ADMIN`, `PROJECT_MANAGER`, `DEVELOPER`, `TESTER` or `DEVOPS_ENGINEER`. A signed-in user without an allowed role goes to `/unauthorized`. The backend independently checks the actor on protected operations.
5. `handleGitHubCallbackParams` selects Connections. An error, cancellation, missing state, invalid positive integer ID or conflicting pending state stops submission. Missing browser state alone does not block the call. The server checks its own stored state and actor.
6. The component sends `stateToken`, `installationId` and `setupAction` to `POST /api/v1/cicd/github/installations/callback`. An in-flight flag and a session marker keyed by state and installation ID suppress repeats. On success it marks completion, clears pending state and refreshes connection data. The component removes callback query parameters using `replaceUrl` on success and handled failure paths.

The browser regression tests simulate a restored authenticated session. A live Keycloak and GitHub round trip is a separate verification step.

## What the Angular types expose

The Java `CicdModels.PipelineDto` includes `inputSchema` and `defaultParameters`. The frontend `PipelineDto` and creation form omit both. A pipeline can therefore require inputs that the dashboard cannot supply. `CicdApiService.triggerBuild` accepts an optional branch override, while the backend additionally accepts an `inputParameters` map. Pipeline details and revision history are API-only here.

`BuildAttemptDto` distinguishes the local attempt number from `githubRunAttempt`. The template shows the GitHub run ID or Jenkins queue/build identifiers, dispatch and execution states, correlation UUID and duration. It does not show every field returned by the DTO. The analysis table displays bugs, vulnerabilities and code smells alongside lifecycle and gate. The image row truncates the digest to 24 characters. Use the full API value when comparing artifact identity.

## Refresh, failures and consequential actions

- `ngOnInit` loads accessible M2 projects, global connections and installations. Eligible registrants also load `/employees/directory`. The first available project is selected automatically. Switching project clears the selected build and attempts.
- `refreshProjectData` issues independent calls for dashboard, repositories, pipelines, builds, quality, artifacts, environments and delivery history. **Reading environments can create the four defaults** when a project has none. The dashboard request controls the loading indicator. Several list subscriptions have no local error handler and old results can remain visible. The component does not cancel all earlier requests when switching projects. A separate `rerunningBuildIds` set disables duplicate rerun requests for the same build until the call completes or fails.
- `setTab` clears messages. It does not start live polling. Backend reconciliation runs independently. **Reconcile** refreshes project data and the selected attempt list on success. `showDispatchResult` distinguishes accepted dispatch, pending GitHub identity and unconfirmed dispatch. A successful HTTP response alone does not establish a successful build.
- **Recover OK** and **Recover Fail** submit an operator decision. Cancelling the note prompt substitutes a default note in the current code. Treat the button itself as consequential. For production approval, the browser asks the operator to confirm provider protection. The server receives a boolean. Non-production decisions send true for this field. A visible approval button can still produce a permission denial.
- [CicdApiService](../../../frontend/src/app/core/services/cicd-api.service.ts) uses [cicd.model.ts](../../../frontend/src/app/shared/models/cicd.model.ts) and `ApiClientService`. Responses use `data`. Action errors often use `err.error.message` with a fallback. Token refresh failure or a 401 clears local authentication and navigates to login through the shared interceptors. This error path does not itself save a callback URL.

**PARTIALLY IMPLEMENTED** overall. Of 61 M3 routes, 43 have Angular service wrappers. `revokeConnection`, `verifyDeployment` and `verifyRollback` have wrappers without dashboard calls. Association, discovery, deployment and rollback initiation methods in the component also lack matching form or button bindings. Consult the [API inventory](M3_INTEGRATIONS_AND_API.md) before assuming a visible workflow.
