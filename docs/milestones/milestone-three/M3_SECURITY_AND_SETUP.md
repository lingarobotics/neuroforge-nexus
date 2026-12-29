# M3 security and local setup

This guide is for administrators and engineers connecting M3 to an existing NeuroForge environment. It describes configuration and code paths. No running service, private connectivity or provider permission is assumed.

## Local prerequisites and boundaries

1. Use the project’s existing M1/M2 configuration, including database access, Keycloak clients and Kafka. [The environment template](../../../.env.example) documents names and placeholders. Supply actual values through protected configuration available to the intended process. Never commit credentials or put them in a workflow input, URL, screenshot or troubleshooting report.
2. [Compose](../../../docker-compose.yml) defines PostgreSQL (host 5433 by default), Keycloak (8082), its bootstrap service and Kafka (9092). It includes neither the application processes nor Jenkins, SonarQube or a registry. A Compose environment file alone does not establish what a separately launched JVM receives.
3. Check the target database before backend startup. [application.yml](../../../backend/src/main/resources/application.yml) defaults to PostgreSQL on `localhost:5433/neuroforge`, Flyway enabled and Hibernate validation. Startup can apply pending migrations. See the [V9–V15 sequence](M3_BACKEND_AND_DATABASE.md#migration-history). V1–V8 remain frozen.
4. With the shared infrastructure and settings provisioned, the repository’s local launch entry points are `mvn spring-boot:run` from `backend/` using Java 25 and `npm start` from `frontend/` with installed dependencies. For an authorized local environment, `docker compose up -d` from the repository root starts the supporting services. These commands can change local state.
5. [Angular runtime configuration](../../../frontend/src/assets/config.json) points to `http://localhost:8081/api/v1`. [The development proxy](../../../frontend/src/proxy.conf.json) forwards `/auth` to port 8082. The issuer default uses `http://localhost:4200/auth/realms/neuroforge-nexus` while the backend retrieves keys through the configured JWKS URI. Keep the issuer consistent with the token and the JWKS endpoint reachable from the backend.
6. For the GitHub App flow, configure the browser setup return to the frontend’s `/cicd` route, locally `http://localhost:4200/cicd`. The separate GitHub webhook targets the externally reachable backend path `/api/v1/cicd/webhooks/github`. A local browser return does not establish inbound webhook connectivity.

[backend/Dockerfile](../../../backend/Dockerfile) packages the backend only. Supply container-reachable database, JWKS, Keycloak administration and Kafka addresses as well as application secrets. The host’s loopback addresses and Compose’s default Kafka advertised listener need separate consideration inside another container. Exposing port 8081 in the image alone does not publish a host port.

### M3 settings

[CicdProperties](../../../backend/src/main/java/com/neuroforge/nexus/cicd/config/CicdProperties.java) binds the `cicd` prefix. The names below are Spring property names. Verify how the actual launcher maps environment names to those properties. The template labels the key `CICD_CREDENTIAL_ENCRYPTION_KEY`. The `cicd.sonar-accounts` settings in `application.yml` contain public validation criteria only.

| Property | Default and use |
|---|---|
| `cicd.credential-encryption-key` | Empty default. **Required at service construction**, including before a first connection is registered. Use a dedicated random 32-byte key encoded with standard Base64. Keep it stable and separate from the admin-transfer key. |
| `cicd.github-app-slug` | Empty. Without it installation initiation links to the generic Apps page. |
| `cicd.github-web-base-url` / `cicd.github-api-base-url` | `https://github.com` for installation links and `https://api.github.com` as the client fallback. Normal API operations pass the registered connection URL. |
| `cicd.github-webhook-secret` | Empty. Fallback only when no nonblank connection secret is found. |
| `cicd.http-connect-timeout-ms` / `cicd.http-read-timeout-ms` | 5,000 / 15,000 ms for clients created by the outbound guard. |
| `cicd.reconciliation-poll-interval-ms` | 30,000 ms fixed delay in `CicdReconciliationScheduler`. |
| `cicd.production-approval-expiry-hours` | 24 hours. The service also uses this setting for other pending deployment approvals. |

## Identity and authorization

[SecurityConfiguration](../../../backend/src/main/java/com/neuroforge/nexus/security/SecurityConfiguration.java) authenticates normal M3 requests as resource-server JWTs, validates issuer and API audience (default `neuroforge-api`), and checks subject and email for ordinary users. The configured scheduler client has a claims exception. It still needs the audience. [AccessService.currentUser](../../../backend/src/main/java/com/neuroforge/nexus/security/AccessService.java) maps the JWT subject to a local employee and filters out `TERMINATED`. A mapped employee can therefore be in a notice period. Selecting a responsible employee has the stricter `ACTIVE` condition.

[CicdAccessService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/security/CicdAccessService.java) grants project access to an administrator, the project owner or a member whose membership has no end timestamp. The service uses the local account’s role. Angular session roles control navigation and visibility separately.

| Operation | Server check |
|---|---|
| List connections/installations, discover installation repositories or Jenkins jobs/parameters | Main JWT chain. These controller methods do not call `activeUser`. Discovery still depends on usable provider configuration. |
| Health check, SonarQube project discovery, registry catalog | Mapped employee, no project check. Health checks record results. |
| Connection registration, approval, secret rotation, revocation, installation approval/disconnect, pipeline approval | Administrator. Controller method security and service-level checks apply. |
| Initiate installation / complete callback | Admin, PM or DevOps to initiate. Initiating account or admin to complete with state. |
| Register repository | Admin or PM with active project access. Responsible employee must be an active admin or PM. Optional supervisor must be admin. |
| Read project data, reconcile a repository or attempt, record/refresh analysis, discover or record images | Project access. These include operations that write state, even for actors without build privileges. |
| Configure/toggle pipelines, associate quality or registry projects, edit environment policy, trigger/cancel/rerun, initiate or report deployment and rollback | Admin, PM or DevOps with active project access. |
| Recover an uncertain attempt | Admin or DevOps with active project access. |
| Decide a pending deployment | Different actor from the initiator with active project access. Admin or PM for production. DevOps is also eligible elsewhere. |

PM means `PROJECT_MANAGER` and DevOps means `DEVOPS_ENGINEER`. The [API inventory](M3_INTEGRATIONS_AND_API.md) gives endpoint-specific scopes. A `DEVELOPER` or `TESTER` can enter the dashboard, but a role alone grants neither project membership nor build authority.

## Connection and credential handling

[ProviderConnectionService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/service/ProviderConnectionService.java) validates the submitted base URL and encrypts nonblank provider and webhook secrets. Public registration starts active with `hostApproved=true`. A private registration starts pending, and approval requires the private-host confirmation. Initial approval need not involve a second administrator.

[CredentialEncryptionService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/security/CredentialEncryptionService.java) uses AES-GCM with a 12-byte random nonce and 128-bit tag. Rotation replaces supplied nonblank provider secrets under the same encryption key. It does not rotate the master key or re-encrypt every record. Local revocation clears both encrypted fields. It cannot invalidate a token at the provider.

| Connection type | Client behaviour | Health probe |
|---|---|---|
| `GITHUB_APP` | App ID and RSA private key for an App JWT, then installation token for repository access | `/app` with App JWT |
| `JENKINS` | Username and API token via Basic auth | `/api/json` |
| `SONARQUBE` | API User Token as Basic username, empty password | Validate authentication, account login and active project keys |
| `DOCKER_REGISTRY` | Basic or token-only bearer for registry operations | `/v2/`, with Basic when username and secret are supplied |

Provider DTOs omit encrypted secret fields. They include connection metadata and health messages. Forms accept plaintext inputs before submission. Webhook payloads, pipeline defaults, attempt inputs and error text have separate storage paths. Credential encryption gives no blanket guarantee for these fields. Use restricted provider permissions and keep publishing credentials in the CI environment. The ADR’s minimum GitHub permissions are design guidance. A successful App probe does not validate repository selection or workflow dispatch permissions.

### SonarQube credential separation

| Purpose | Credential | Where it belongs |
|---|---|---|
| Scanner execution | `SONAR_TOKEN` (Global Analysis Token) | Jenkins credential `sonarqube-token` used by `Jenkinsfile.analysis` and the scanner secrets in GitHub Actions |
| Nexus Web API | `SONAR_API_TOKEN` (User Token for `neuroforge-integration`) | Protected input to an administrator's rotation request for connection `8`. Subsequent requests use that connection's encrypted credential. |

Nexus never reads `SONAR_API_TOKEN` as a runtime override. Changing a local variable alone leaves the database unchanged. Keep the existing encryption key and the webhook secret. The `cicd.sonar-accounts` entry for ID `8` pins the local server, account and project below. Review this non-secret mapping when deploying to another installation where IDs may differ. Connections without a policy still check authentication, a nonempty login and each active project during health checks and credential replacement.

#### Rotate and verify connection 8

1. Confirm the updated backend is running. Use a signed-in Nexus administrator and a trusted client with request logging and history disabled. Use HTTPS outside isolated loopback development. Check `GET /api/v1/cicd/connections?providerType=SONARQUBE` for active, approved connection `8` at `http://localhost:9000`. Confirm active association `1` for `neuroforge-nexus` on Nexus project `2` and approved pipeline `5`. Stop if identity, authorization or destination is uncertain.
2. Send `POST /api/v1/cicd/connections/8/rotate-secret` with JSON field `secretCredential` populated in memory from the protected `SONAR_API_TOKEN` value. Omit `webhookSecret`. Never put credentials in URLs, command arguments, transcripts or troubleshooting output. The server validates the candidate before saving. A failed validation leaves both encrypted values intact.
3. Check HTTP 200, `data.id` equal to `8`, `data.status` equal to `ACTIVE` and a new `data.credentialRotatedAt`. Rotation clears stale health information. Send `POST /api/v1/cicd/connections/8/health-check` and require `data.lastHealthStatus` equal to `HEALTHY`. HTTP 200 alone only confirms that the check completed.
4. Read `GET /api/v1/code-analysis/projects/2/associations/1/measures` with project access. Verify the component key and recheck association `1` and pipeline `5`. Health and measures exercise the stored credential. A direct SonarQube request from a local shell cannot establish which credential Nexus uses.
5. For an existing correlated report, check the matching CE task, analysis ID and gate using [the integration rules](M3_INTEGRATIONS_AND_API.md#sonarqube-server). If no corresponding analysis exists in Nexus, leave that live check unverified. Avoid creating evidence or starting a build for a credential check.

If validation fails, check the configured account and [endpoint permissions](M3_INTEGRATIONS_AND_API.md#sonarqube-server). For a later rollback, repeat the same validated rotation with a retained, authorized User Token for this account. Keep the scanner credential in CI.

### Outbound destination checks

**PARTIALLY IMPLEMENTED.** [OutboundConnectionGuard](../../../backend/src/main/java/com/neuroforge/nexus/cicd/security/OutboundConnectionGuard.java) validates HTTP(S) URLs and host presence, rejects embedded user information and explicitly named metadata endpoints, and classifies local names, failed DNS resolution, loopback, link/site-local, multicast, carrier-grade NAT and other restricted addresses. Its JDK HTTP client disables redirects and uses the default TLS configuration for HTTPS.

- The boolean argument permits restricted destinations and plain HTTP. Registration passes the requested private-host flag. SonarQube requests using a saved connection require both `privateHost` and `hostApproved` for this exception.
- The GitHub API client passes false independently. A configured API URL is not proof of GitHub domain ownership.
- DNS inspection precedes the actual connection. The guard does not pin the verified address or compare the connected peer. Full DNS-rebinding prevention and transport security for approved HTTP endpoints are **UNVERIFIED**. Prefer HTTPS and independent network egress restrictions.

## Webhook authentication and replay

[CicdWebhookSecurityConfig](../../../backend/src/main/java/com/neuroforge/nexus/cicd/security/CicdWebhookSecurityConfig.java) defines an ordered, stateless, CSRF-disabled chain for `/api/v1/cicd/webhooks/**`. It permits POST and OPTIONS, denies other methods and leaves provider authentication to [WebhookProcessingService](../../../backend/src/main/java/com/neuroforge/nexus/cicd/service/WebhookProcessingService.java).

| Provider | Authentication of a new delivery | Correlation and effect |
|---|---|---|
| GitHub | HMAC-SHA256 over the raw UTF-8 body with `sha256=` header prefix. Takes the first nonblank GitHub App webhook secret in connection ID order, then the configured fallback. | `workflow_run` requires a registered repository and exactly one bound attempt for the run ID, followed by identity and status validation. Unbound runs await polling. Installation deletion revokes linked repositories, suspension changes installation status and unsuspension writes active. |
| Jenkins | Shared secret comparison against the connection resolved through payload `correlationUuid`. No body HMAC. | Reads optional `buildNumber` and `buildUrl` and maps `status`. No separate job, queue and provider identity comparison was found. Unknown status can leave the attempt unchanged even for a processed event. |
| SonarQube | Unprefixed HMAC-SHA256 over the raw UTF-8 body using the connection found via `taskId`. | Requires an existing analysis for the CE task. A valid event causes a fresh SonarQube query. It cannot create the original task association. |

**Replay protection is partial.** Required delivery headers (and GitHub event type) are checked first. An existing `(provider_type, delivery_id)` returns the stored event **before** signature revalidation. The original record, including a rejection, can therefore determine a later response. V15 enforces a unique pair. Concurrent insert conflicts need not return the same response as a sequential duplicate. No timestamp freshness window is enforced.

For new deliveries, malformed JSON or missing required identifiers can yield 400. With parseable input, an invalid signature or unresolved Jenkins/SonarQube secret produces a stored `REJECTED` event and 401 via `noRollbackFor`. A GitHub handler exception can produce `FAILED`. A 200 response can describe an ignored, failed or previously rejected event. Inspect the event status and the correlated record. Retain raw payloads and processing notes as potentially sensitive data.
