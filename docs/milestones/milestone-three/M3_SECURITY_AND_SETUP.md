# M3 Security and Local Setup

This guide describes the security model, configuration requirements, and local setup procedures for administrators and engineers connecting Milestone 3 (M3) integrations to an existing NeuroForge environment.

It documents implementation behavior and operational boundaries. Configuration examples do not imply that a provider is reachable, credentials are valid, external permissions have been granted, or a deployment is production-ready. Verify each environment independently.

## Local prerequisites and boundaries

1. Use the project's existing M1/M2 infrastructure and configuration, including PostgreSQL, Keycloak clients, and Kafka. The [environment template](../../../.env.example) documents configuration names and placeholders. Supply actual values through protected configuration available to the intended process. Never commit credentials or expose them in workflow inputs, URLs, screenshots, logs, or troubleshooting reports.

2. [Docker Compose](../../../docker-compose.yml) defines PostgreSQL (host port 5433 by default), Keycloak (8082), its bootstrap service, and Kafka (9092). It does not define the application processes, Jenkins, SonarQube, an OCI registry, or the Windows Docker Gateway. Starting Compose therefore does not establish that those integrations are running.

3. Check the target database before backend startup. [application.yml](../../../backend/src/main/resources/application.yml) defaults to PostgreSQL at `localhost:5433/neuroforge`, enables Flyway, and configures Hibernate schema validation. Startup can apply pending migrations. Review the complete migration history in [M3 Backend and Database](M3_BACKEND_AND_DATABASE.md#migration-history). V1–V8 remain the frozen M1/M2 baseline. Do not assume that every migration present in source control has already been applied to every database.

4. With shared infrastructure and settings provisioned, the repository's local launch entry points are:
   - `mvn spring-boot:run` from `backend/`, using Java 25.
   - `npm start` from `frontend/`, with frontend dependencies installed.
   - `docker compose up -d` from the repository root to start the supporting Compose services in an authorized local environment.

   These commands can change local state. Review the target environment and configuration before running them.

5. [Angular runtime configuration](../../../frontend/src/assets/config.json) points to `http://localhost:8081/api/v1`. The [development proxy](../../../frontend/src/proxy.conf.json) forwards `/auth` to port 8082. The issuer default uses `http://localhost:4200/auth/realms/neuroforge-nexus`, while the backend retrieves signing keys through the configured JWKS URI. Keep the issuer consistent with the token and ensure that the JWKS endpoint is reachable from the backend process.

6. For the GitHub App flow, configure the browser setup return to the frontend's `/cicd` route, locally `http://localhost:4200/cicd`. The separate GitHub webhook targets the externally reachable backend path `/api/v1/cicd/webhooks/github`. A successful browser return does not establish inbound webhook connectivity.

[backend/Dockerfile](../../../backend/Dockerfile) packages the backend only. Supply container-reachable database, JWKS, Keycloak administration, and Kafka addresses, together with application secrets. Host loopback addresses and Compose's default Kafka advertised listener require separate consideration when the backend runs in another container. Exposing port 8081 in the image does not itself publish a host port.

## M3 application settings

[CicdProperties](../../../backend/src/main/java/com/neuroforge/nexus/cicd/config/CicdProperties.java) binds the `cicd` prefix. The following are Spring property names. Verify how the actual launcher maps environment variables to these properties. The environment template labels the credential key `CICD_CREDENTIAL_ENCRYPTION_KEY`.

The `cicd.sonar-accounts` settings in `application.yml` contain public validation criteria, not provider credentials.

| Property | Default and use |
|---|---|
| `cicd.credential-encryption-key` | Empty default. Required at service construction, including before a first connection is registered. Use a dedicated random 32-byte key encoded with standard Base64. Keep it stable and separate from the admin-transfer key. |
| `cicd.github-app-slug` | Empty. Without it, installation initiation links to the generic GitHub Apps page. |
| `cicd.github-web-base-url` / `cicd.github-api-base-url` | `https://github.com` for installation links and `https://api.github.com` as the client fallback. Normal API operations use the URL associated with the registered connection. |
| `cicd.github-webhook-secret` | Empty. Fallback only when no nonblank GitHub App connection secret is found. |
| `cicd.http-connect-timeout-ms` / `cicd.http-read-timeout-ms` | 5,000 / 15,000 ms for clients created by the outbound guard. |
| `cicd.reconciliation-poll-interval-ms` | 30,000 ms fixed delay in `CicdReconciliationScheduler`. |
| `cicd.production-approval-expiry-hours` | 24 hours. The service also uses this setting for other pending deployment approvals. |

Do not infer additional Docker Gateway, registry, or provider-specific settings from these properties. Inspect the relevant configuration classes and deployment environment before provisioning those integrations.

## Identity and authorization

[SecurityConfiguration](../../../backend/src/main/java/com/neuroforge/nexus/security/SecurityConfiguration.java) authenticates normal M3 requests as resource-server JWTs. It validates the issuer and API audience (default `neuroforge-api`) and checks subject and email for ordinary users. The configured scheduler client has a claims exception but still requires the audience.

[AccessService.currentUser](../../../backend/src/main/java/com/neuroforge/nexus/security/AccessService.java) maps the JWT subject to a local employee and filters out `TERMINATED`. A mapped employee can therefore be in a notice period. Selecting a responsible employee has the stricter `ACTIVE` condition.

[CicdAccessService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/security/CicdAccessService.java) grants project access to an administrator, the project owner, or a member whose membership has no end timestamp. The service uses the local account's role. Angular session roles separately control navigation and visibility; frontend visibility is not a substitute for backend authorization.

| Operation | Server-side authorization |
|---|---|
| List connections/installations, discover installation repositories, or discover Jenkins jobs/parameters | Main JWT chain. These controller methods do not call `activeUser`. Discovery still depends on usable provider configuration. |
| Health check, SonarQube project discovery, registry catalog | Mapped employee, without a project check. Health checks record results. |
| Connection registration, approval, secret rotation, revocation, installation approval/disconnect, pipeline approval | Administrator. Controller method security and service-level checks apply. |
| Initiate installation / complete callback | Admin, PM, or DevOps to initiate. Initiating account or admin to complete with state. |
| Register repository | Admin or PM with active project access. Responsible employee must be an active admin or PM. Optional supervisor must be admin. |
| Read project data, reconcile a repository or attempt, record/refresh analysis, discover or record images | Project access. These include operations that write state, even for actors without build privileges. |
| Configure/toggle pipelines, associate quality or registry projects, edit environment policy, trigger/cancel/rerun, initiate or report deployment and rollback | Admin, PM, or DevOps with active project access. |
| Recover an uncertain attempt | Admin or DevOps with active project access. |
| Decide a pending deployment | Different actor from the initiator with active project access. Admin or PM for production. DevOps is also eligible elsewhere. |

PM means `PROJECT_MANAGER`; DevOps means `DEVOPS_ENGINEER`. The [M3 API inventory](M3_INTEGRATIONS_AND_API.md) provides endpoint-specific scopes.

A `DEVELOPER` or `TESTER` can enter the dashboard, but a role alone grants neither project membership nor build authority.

### Docker Engine and registry authorization boundaries

Docker Engine access and OCI registry access are separate integration boundaries.

- Docker Engine registration and global Engine discovery/observation are administrator-controlled operations.
- Project-scoped operations remain subject to project access checks.
- Registry discovery and local observation use the existing M3 provider-connection model. Global discovery is administrator-controlled; project associations and project-scoped evidence use the relevant project access checks.
- The OCI registry integration is read-only. It does not publish images, mutate registry repositories or tags, initiate deployments, or copy artifacts between registries.
- A registry connection does not grant access to a Docker Engine. An Engine connection does not grant registry credentials.

Do not treat a visible frontend action as proof that the backend permits the operation. The backend remains authoritative.

## Connection and credential handling

[ProviderConnectionService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/service/ProviderConnectionService.java) validates submitted base URLs and encrypts nonblank provider and webhook secrets.

Public registration starts active with `hostApproved=true`. A private registration starts pending, and approval requires private-host confirmation. Initial approval does not necessarily involve a second administrator.

[CredentialEncryptionService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/security/CredentialEncryptionService.java) uses AES-GCM with a 12-byte random nonce and a 128-bit authentication tag.

- Rotation replaces supplied nonblank provider secrets under the same encryption key.
- Rotation does not rotate the master key or re-encrypt every stored record.
- Local revocation clears both encrypted fields.
- Local revocation cannot invalidate a token at the external provider.

| Connection type | Client behavior | Health probe |
|---|---|---|
| `GITHUB_APP` | App ID and RSA private key for an App JWT, followed by an installation token for repository access. | `/app` with App JWT. |
| `JENKINS` | Username and API token through HTTP Basic authentication. | `/api/json`. |
| `SONARQUBE` | API User Token as the Basic-auth username, with an empty password. | Validates authentication, account login, and active project keys. |
| `DOCKER_REGISTRY` | Basic authentication or token-based bearer authentication for registry operations. Anonymous access is also supported where the registry permits it. | `/v2/`, with Basic authentication when username and secret are supplied. |

Provider DTOs omit encrypted secret fields. They include connection metadata and health messages. Forms accept plaintext inputs before submission.

Webhook payloads, pipeline defaults, attempt inputs, and error text have separate storage paths. Credential encryption does not provide a blanket guarantee for these fields. Use restricted provider permissions and keep publishing credentials in the CI environment.

The ADR's minimum GitHub permissions are design guidance. A successful App probe does not validate repository selection or workflow-dispatch permissions.

### SonarQube credential operations

The scanner credential and NeuroForge Nexus Web API credential are distinct. Connection-specific rotation and verification require additional checks.

See [SonarQube credential separation and rotation](sonarqube/SONARQUBE_INTEGRATION.md#credential-separation-and-rotation), including the dedicated integration account procedure and its safeguards.

### Outbound destination checks

<bold>PARTIALLY IMPLEMENTED.</bold> [OutboundConnectionGuard](../../../backend/src/main/java/com/neuroforge/nexus/cicd/security/OutboundConnectionGuard.java) validates HTTP(S) URLs and host presence, rejects embedded user information and explicitly named metadata endpoints, and classifies local names, failed DNS resolution, loopback, link/site-local, multicast, carrier-grade NAT, and other restricted addresses.

- The boolean argument permits restricted destinations and plain HTTP. Registration passes the requested private-host flag.
- SonarQube requests using a saved connection require both `privateHost` and `hostApproved` for this exception.
- The GitHub API client passes `false` independently. A configured API URL is not proof of GitHub domain ownership.
- DNS inspection precedes the actual connection. The guard does not pin the verified address or compare the connected peer.
- Full DNS-rebinding prevention and transport security for approved HTTP endpoints remain **UNVERIFIED**.

Prefer HTTPS and independent network egress restrictions. A successful URL validation is not proof that the connected service is the intended provider.

## Docker Engine connectivity and gateway security

Docker Engine connectivity is a separate integration from the `DOCKER_REGISTRY` provider connection.

The Windows Docker Gateway provides the transport boundary between the NeuroForge backend and the local Docker Desktop Engine. The verified local workflow uses:

- Docker Desktop's Windows named pipe as the local Engine transport.
- A separately running gateway exposing an HTTPS endpoint.
- Mutual TLS (mTLS) between the backend and gateway.
- Gateway-side client certificate validation and an allowed-client certificate thumbprint.
- The Docker Engine API through the gateway rather than a direct Docker socket mount into the backend container.

The verified local gateway endpoint is `https://127.0.0.1:23760`. This is an environment-specific endpoint, not a universal deployment default.

### Gateway setup and trust

1. Start Docker Desktop and confirm that its Engine is available.
2. Provision the gateway's server and client certificate material using the repository's gateway configuration and documented procedure.
3. Configure the gateway to trust the intended client certificate and verify the allowed-client thumbprint.
4. Configure the backend to trust the gateway server certificate and present the intended client certificate.
5. Confirm that the gateway can access the intended Docker Desktop named pipe.
6. Start or restart the gateway after certificate or allowlist changes.
7. Register the Engine through the NeuroForge UI and verify the resulting connection and health state.
8. Inspect inventory using the intended read-only workflow.

The allowed-client thumbprint is security-sensitive configuration. A mismatch can prevent the backend from establishing the gateway connection even when the gateway process is running. Restart the gateway after correcting its trust configuration so the active process uses the intended settings.

Do not disable certificate validation as a troubleshooting shortcut. Do not expose the gateway beyond its intended network boundary.

### Docker API negotiation

The Docker client validates the daemon-reported API range and negotiates against the tested client range of API versions 1.43 through 1.47.

For example, a daemon reporting support from API 1.44 through 1.57 negotiates API 1.47. A daemon whose minimum supported API version exceeds 1.47 is rejected.

The daemon's maximum API version is not evidence that the client supports that version. Keep compatibility claims tied to the implemented negotiation range.

### Engine access and operational limits

- Docker Engine inventory and registry inventory are separate observations.
- Engine access is privileged infrastructure access. Protect the gateway, certificates, Docker Desktop account, and host accordingly.
- Do not expose a Docker socket or equivalent host-control interface to untrusted workloads.
- Do not interpret an Engine health check as proof that every inventory or lifecycle operation has succeeded.
- Inventory collection is bounded. The current collection cap is 2,000 observations.
- A collection that reaches the cap is incomplete. Destructive removal reconciliation is skipped.
- Partial collections retain previous inventory, do not advance the last complete inventory timestamp, and mark collection status and metrics as incomplete.
- The in-memory in-flight guard coordinates manual and scheduled collection within the running service instance. The database lease is a persistence model, not distributed coordination. Multi-instance deployment requires single-instance operation or external coordination.

The gateway and Engine integration should be treated as a privileged administrative boundary, not as a general-purpose remote Docker API.

## OCI registry security and read-only behavior

The OCI registry integration uses the existing M3 provider-connection model and the `DOCKER_REGISTRY` connection type. It preserves existing provider-connection identity, encrypted credential handling, project associations, and evidence relationships.

The integration is designed for bounded, read-only registry observation.

### Supported authentication

Registry access supports:

- Anonymous registry access where permitted.
- HTTP Basic authentication.
- Direct bearer-token authentication.
- Bearer challenge authentication using a registry-provided token realm.

For challenge-based authentication:

- Same-origin token realms are supported.
- Additional authentication origins require explicit allowlisting.
- Do not assume that a registry challenge authorizes arbitrary outbound requests to its token realm.

Credentials must be sent over HTTPS. Do not submit registry usernames or secrets to a plain HTTP endpoint.

### Private destinations and local development

A local Generic OCI registry can use an explicit loopback HTTP origin such as `http://localhost:5000` when anonymous access is intentionally configured.

The backend classifies loopback destinations as private. Private-destination approval must be explicit before testing or using the connection.

The verified local registry workflow uses:

- Registry origin: `http://localhost:5000`.
- Registry container: `nexus-local-registry`.
- Persistent volume: `nexus-registry-data`.
- Connection type: `DOCKER_REGISTRY`.
- Anonymous loopback access explicitly approved for the local registry.

This is a local development exception, not a recommendation to transmit credentials over HTTP. Registry credentials require HTTPS.

### Bounded discovery

Registry discovery is intentionally bounded:

| Resource | Limit |
|---|---:|
| Repository catalog pages | 10 |
| Repositories | 500 |
| Tags per repository | 100 |
| Manifests per repository | 128 |

These limits constrain discovery work. Reaching a limit or encountering an incomplete scan must not be represented as proof that the registry contains no additional resources.

Incomplete-scan observations are retained according to the implemented collection behavior. Do not interpret an incomplete scan as a complete registry snapshot.

### Read-only boundary

The registry integration supports discovery and observation. It does not:

- Push or publish images.
- Delete repositories, tags, or manifests.
- Modify registry metadata.
- Deploy images.
- Trigger builds or CI publication.
- Copy artifacts between registries.
- Create publisher credentials.

The registry integration also does not replace Docker Engine inventory. Engine collection supplies separate local container and image observations. Registry tags and manifests represent registry-side artifacts.

A registry manifest digest and a Docker image configuration ID are different identities. Do not treat them as interchangeable.

## Webhook authentication and replay

[CicdWebhookSecurityConfig](../../../backend/src/main/java/com/neuroforge/nexus/cicd/security/CicdWebhookSecurityConfig.java) defines an ordered, stateless, CSRF-disabled chain for `/api/v1/cicd/webhooks/**`. It permits POST and OPTIONS, denies other methods, and leaves provider authentication to [WebhookProcessingService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/service/WebhookProcessingService.java).

| Provider | Authentication of a new delivery | Correlation and effect |
|---|---|---|
| GitHub | HMAC-SHA256 over the raw UTF-8 body with the `sha256=` header prefix. Takes the first nonblank GitHub App webhook secret in connection ID order, then the configured fallback. | `workflow_run` requires a registered repository and exactly one bound attempt for the run ID, followed by identity and status validation. Unbound runs await polling. Installation deletion revokes linked repositories, suspension changes installation status, and unsuspension writes active. |
| Jenkins | Shared-secret comparison against the connection resolved through payload `correlationUuid`. No body HMAC. | Reads optional `buildNumber` and `buildUrl` and maps `status`. No separate job, queue, and provider identity comparison was found. Unknown status can leave the attempt unchanged even for a processed event. |
| SonarQube | Unprefixed HMAC-SHA256 over the raw UTF-8 body using the connection found through `taskId`. | Requires an existing analysis for the CE task. A valid event causes a fresh SonarQube query. It cannot create the original task association. |

**Replay protection is partial.**

Required delivery headers, and GitHub event type, are checked first. An existing `(provider_type, delivery_id)` returns the stored event before signature revalidation. The original record, including a rejection, can therefore determine a later response. V15 enforces a unique pair. Concurrent insert conflicts need not return the same response as a sequential duplicate. No timestamp freshness window is enforced.

For new deliveries:

- Malformed JSON or missing required identifiers can yield HTTP 400.
- With parseable input, an invalid signature or unresolved Jenkins/SonarQube secret produces a stored `REJECTED` event and HTTP 401 through `noRollbackFor`.
- A GitHub handler exception can produce `FAILED`.
- HTTP 200 can describe an ignored, failed, or previously rejected event.

Inspect the event status and correlated record rather than interpreting the HTTP status alone. Retain raw payloads and processing notes as potentially sensitive data.

## Operational verification checklist

Before treating an M3 integration as ready in a local or shared environment, verify the relevant boundaries independently.

| Area | Verification |
|---|---|
| Database | Confirm the configured database, Flyway migration history, and Hibernate validation outcome. |
| Keycloak | Confirm issuer consistency, API audience, JWKS reachability, and scheduler-client configuration. |
| Credential encryption | Confirm the required encryption key is available to the backend process and remains stable across restarts. |
| Provider connections | Verify the saved connection's destination, approval state, health status, and least-privilege credentials. |
| GitHub App | Verify App authentication, installation access, repository selection, workflow dispatch permissions, and external webhook reachability separately. |
| Jenkins | Verify API authentication and the required job and pipeline permissions. |
| SonarQube | Verify the scanner credential separately from the Nexus API credential, along with project access and analysis retrieval. |
| Docker Gateway | Verify certificate trust in both directions, the allowed-client thumbprint, named-pipe connectivity, Engine health, and inventory collection. |
| OCI registry | Verify destination approval, HTTPS when credentials are used, authentication behavior, and bounded discovery results. |
| Webhooks | Verify external reachability, provider secret configuration, signature validation, delivery identity, and persisted event outcome. |
| Frontend | Verify runtime API configuration and authentication proxy behavior independently from backend connectivity. |

A successful health check proves only the specific probe that was executed. It does not establish all provider permissions, webhook delivery, workflow execution, inventory completeness, or end-to-end integration correctness.

For feature-specific API, database, and verification details, see:

- [M3 Integrations and API](M3_INTEGRATIONS_AND_API.md)
- [M3 Backend and Database](M3_BACKEND_AND_DATABASE.md)
- [M3 Schema Reference](M3_SCHEMA_REFERENCE.md)
- [M3 Verification and Traceability](M3_VERIFICATION_AND_TRACEABILITY.md)
- [OCI Registry Integration](docker/registry/OCI_REGISTRY.md)
- [SonarQube Integration](sonarqube/SONARQUBE_INTEGRATION.md)