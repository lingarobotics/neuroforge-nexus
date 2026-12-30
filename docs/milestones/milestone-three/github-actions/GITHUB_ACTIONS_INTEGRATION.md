# GitHub App and Actions Integration

This guide documents GitHub.com App installation authorization, repository access, and the boundary between GitHub App authorization and GitHub Actions execution.

The shared [REST route inventory and request contracts](../M3_INTEGRATIONS_AND_API.md) remain authoritative for API paths, access codes, and JSON request fields. See also [Security and Setup](../M3_SECURITY_AND_SETUP.md), the [browser callback flow](../M3_FRONTEND_OPERATIONS.md#github-app-return-through-login), and the [GitHub Actions Pipeline Reference](GITHUB_ACTIONS_PIPELINE_REFERENCE.md).

## 1. Scope and Ownership

GitHub App authorization and GitHub Actions execution are separate responsibilities:

- **GitHub App:** Authorizes NeuroForge to access repositories through an installation.
- **GitHub Actions:** Acts as an execution provider for workflows.

Registering a GitHub App connection or completing an installation does not itself execute a workflow. GitHub Enterprise Server is outside the current M3 scope.

## 2. Installation Lifecycle

`GitHubIntegrationService` manages installation initiation, callback processing, approval, and disconnection.

Source: [`GitHubIntegrationService.java`](../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/github/GitHubIntegrationService.java)

### 2.1 Installation initiation

The service generates a UUID state value associated with an active GitHub App connection.

The installation URL depends on the `cicd.github-app-slug` configuration:

- When the App slug is configured, the returned URL targets that GitHub App installation page and carries the generated state.
- When the slug is not configured, the returned URL uses GitHub's generic `/apps` page.

The state value is subsequently used to correlate and validate the callback.

### 2.2 Callback validation

`handleCallback` locks the installation record associated with the supplied state before processing the callback.

The callback rejects the following conditions:

| Condition | HTTP status |
|---|---:|
| Unknown state | 404 |
| Unrelated actor who is not an administrator | 403 |
| Installation cancellation or invalid installation ID | 400 |
| Revoked installation or conflicting installation reuse | 409 |
| Initial callback received more than 30 minutes after initiation | 410 |

A repeated callback for the same installation ID can return the existing record before the state-age check. This behavior remains subject to the preceding actor, cancellation, and installation validation checks.

A different installation row cannot claim an installation ID already associated with another row.

### 2.3 Authorization and approval states

During callback processing, the service sets `AUTHORIZED` in memory and persists the installation as `PENDING_APPROVAL`.

GitHub installation metadata is requested only when the required App credentials and App ID are available.

Administrator approval transitions the installation directly to `ACTIVE`.

These states represent distinct lifecycle steps: a successful GitHub callback does not automatically grant the installation active status in NeuroForge.

### 2.4 Browser return and REST callback

The browser returns through the Angular `/cicd` route. The authenticated REST callback is a subsequent POST request.

The [Frontend Operations Guide](../M3_FRONTEND_OPERATIONS.md#github-app-return-through-login) documents the browser-side handling, including:

- Installation state storage.
- Authentication and login restoration.
- Role guards.
- Duplicate callback suppression.
- Callback query-parameter cleanup.

Browser-side handling does not replace server-side state correlation, actor authorization, or callback validation.

### 2.5 Disconnection

Disconnecting an installation revokes its local NeuroForge installation and repository records.

The disconnect method does not call GitHub to uninstall the App. Local revocation must therefore not be interpreted as confirmation that the GitHub-side installation has been removed.

## 3. Repository, Branch, and Workflow Access

`GitHubApiClient` handles authenticated GitHub API requests.

Source: [`GitHubApiClient.java`](../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/github/GitHubApiClient.java)

### 3.1 App authentication

The client:

- Signs GitHub App JWTs using RS256.
- Supports PKCS#8 and PKCS#1 PEM private-key formats.
- Requests installation access tokens for subsequent installation-scoped API operations.

### 3.2 Listing behavior and pagination

Repository, branch, and workflow listing operations request up to 100 items.

The current implementation does not follow subsequent pages. Results are therefore limited to the first requested page when GitHub returns more than 100 items.

### 3.3 Repository registration

Repository registration accepts the supplied external repository ID and repository metadata.

The external repository ID is the stable identity used for subsequent reconciliation. The local NeuroForge repository record is not interchangeable with GitHub's external repository ID.

### 3.4 Repository reconciliation

`reconcileRepository` looks up the repository using its immutable external repository ID and refreshes the stored metadata snapshots.

The implementation has the following status behavior:

- If installation access is unavailable, the repository is marked unavailable.
- If the GitHub lookup throws an exception, the repository is marked unavailable.
- If the lookup succeeds and the repository full name has changed, the record is explicitly set to `ACTIVE`.
- If the lookup succeeds with the same full name, the refresh does not necessarily clear a previously recorded unavailable status.

Consequently, a successful same-name metadata refresh does not by itself guarantee that an earlier unavailable status is cleared.

### 3.5 Related API contracts

The [REST API Reference](../M3_INTEGRATIONS_AND_API.md#connections-installations-and-repositories) is authoritative for installation and repository endpoints, access codes, request contracts, and Angular wrapper coverage.

It also distinguishes:

- GitHub's numeric installation ID.
- NeuroForge's local installation database row ID.

These identifiers serve different purposes and must not be treated as interchangeable.

## 4. Security and Verification Boundaries

The [Security and Setup Guide](../M3_SECURITY_AND_SETUP.md) documents the security controls surrounding GitHub integration, including:

- Connection credential encryption.
- Callback state validation.
- GitHub webhook signature validation.
- Webhook delivery handling.
- Outbound connection limitations.

The [Architecture Decision Record](../M3_ARCHITECTURE_DECISION_RECORD.md#b-github-app-authorization) records the intended GitHub App permissions separately from observed implementation behavior.

### 4.1 What an App probe establishes

A successful GitHub App connection probe does not establish that all downstream integration operations work.

In particular, it does not independently verify:

- Repository selection and registration.
- Branch and workflow discovery beyond the observed API response.
- GitHub Actions workflow dispatch.
- Successful execution by the external provider.

The [Verification and Traceability Matrix](../M3_VERIFICATION_AND_TRACEABILITY.md) records observed outcomes and distinguishes them from behavior that remains unverified.

