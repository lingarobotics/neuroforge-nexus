# Keycloak Configuration

**Project:** NeuroForge Nexus  
**Milestone:** 01  
**Component:** Identity and Authentication  
**Identity Provider:** Keycloak 26.0.7  
**Realm:** `neuroforge-nexus`  
**Configuration Source:** `keycloak/realm-config.json`

---

## 1. Purpose

NeuroForge Nexus uses Keycloak as its centralized identity provider.

Keycloak manages user identities, credentials, and authentication. Application-specific authorization, including employee roles and employment eligibility, remains the responsibility of the Spring Boot backend and PostgreSQL.

| Component | Responsibility |
|---|---|
| Keycloak | User identity, password management, and authentication |
| Spring Boot + PostgreSQL | Application roles, employment status, and authorization |

Keycloak establishes who the user is. NeuroForge Nexus determines what that authenticated user is permitted to do.

## 2. Keycloak Infrastructure

The local Docker Compose stack runs Keycloak 26.0.7 and imports the realm configuration from:

`keycloak/realm-config.json`

The Keycloak container is published on host port `8082`, with container HTTP port `8080`. Keycloak is configured with the `/auth` relative path and the browser-facing hostname `http://localhost:4200/auth`.

The local browser-facing base URL is:

`http://localhost:4200/auth`

The host-published Keycloak base URL is:

`http://localhost:8082/auth`

Other containers on the Compose network can reach Keycloak at:

`http://keycloak:8080/auth`

The Spring Boot backend runs on the host, not inside the Compose network. It therefore uses host-reachable Keycloak endpoints rather than the Docker-only hostname `keycloak`.

### 2.1 Realm import and persistence

The realm is named:

`neuroforge-nexus`

Compose mounts `keycloak/realm-config.json` into Keycloak's import directory and starts Keycloak with `--import-realm`.

This configures startup-time realm import behavior. It does not mean that every subsequent edit to the JSON file automatically overwrites an already initialized persistent realm. Existing realm state must be managed deliberately; do not delete the database volume merely to force an import.

## 3. Client Architecture

Two Keycloak clients serve separate responsibilities.

| Client | Type | Responsibility |
|---|---|---|
| `neuroforge-client` | Public | Angular browser authentication |
| `neuroforge-backend` | Confidential | Backend-to-Keycloak identity management |

### 3.1 Angular public client

The Angular application uses `neuroforge-client`.

Its authentication configuration uses:

- OpenID Connect Authorization Code Flow.
- PKCE with S256.
- Disabled implicit flow.
- Disabled Direct Access Grants.

The client is public because a browser application cannot securely protect a confidential client secret.

The Angular application redirects users to Keycloak for authentication. Password entry and credential verification remain within Keycloak's hosted authentication interface. Angular does not collect or forward user passwords to Spring Boot.

The browser-facing Keycloak URL is supplied by `frontend/src/assets/config.json`. During local development, the Angular proxy in `frontend/src/proxy.conf.json` forwards `/auth` requests to the Keycloak host port while preserving the `/auth` path.

### 3.2 Backend confidential client

The Spring Boot backend uses `neuroforge-backend` for authorized Keycloak administration operations, particularly identity provisioning and management.

The client uses confidential client authentication and the Client Credentials Flow. Its service account receives explicitly mapped permissions.

The client secret is supplied through:

`KEYCLOAK_ADMIN_CLIENT_SECRET`

The secret must remain on the backend/bootstrap side. It must never be exposed to Angular, included in frontend build artifacts, or committed as a real secret.

## 4. Service Account Permissions

The backend service account requires permissions to create and inspect employee identities.

| Realm-management role | Purpose |
|---|---|
| `manage-users` | Manage user identities |
| `view-users` | View user information |

The Keycloak bootstrap process configures the required service-account role mappings. The confidential client has `fullScopeAllowed` disabled, so the required permissions must be explicitly mapped.

This follows the principle of least privilege: the service account receives the permissions required for its operations rather than unrestricted administrative access.

The Keycloak master-realm bootstrap administrator is an infrastructure operator account. It is not the NeuroForge application administrator and must not be treated as an application `ADMIN`.

## 5. Access Token Validation

The Angular public client is configured with an audience mapper that adds:

`neuroforge-api`

to access tokens intended for the NeuroForge backend.

The Spring Boot resource server validates incoming JWTs using its configured issuer and JWKS endpoint. The backend also validates the configured audience.

The intended validation requirements include:

- Valid JWT signature.
- Expected issuer.
- Valid token time claims, including expiration.
- Required subject and email claims.
- Expected API audience: `neuroforge-api`.

### 5.1 Issuer and audience

The `iss` claim identifies the token issuer. It must match the backend's configured issuer URI.

The `aud` claim identifies the intended token audience. The backend requires the configured API audience.

The `azp` claim identifies the authorized party associated with the token. It is not a substitute for audience validation.

A token issued by the expected identity provider is not automatically valid for every application. Audience validation ensures that the token is intended for the NeuroForge API.

## 6. Application Authorization Boundary

Keycloak authenticates users, but it is not the authority for NeuroForge Nexus application roles.

Application roles and employment status are maintained in PostgreSQL. The backend resolves the authenticated Keycloak subject against application employee records and evaluates the corresponding authorization information for protected operations.

The application does not use Keycloak role claims as its source of application authorization.

### 6.1 Role selection during login

The unified login interface may include a requested application role. That selection is not proof of authorization and cannot grant privileges.

The backend checks the authenticated identity against its PostgreSQL employee record and uses the database-backed application role.

For example, selecting `ADMIN` does not grant administrator access to an identity whose application role is `DEVELOPER`.

**Architectural decision:** Identity-provider authentication and application authorization remain separate. Client-side role selection and identity-provider role claims cannot independently grant NeuroForge application privileges.

## 7. Initial Administrator Bootstrap

The initial application administrator is provisioned through a controlled bootstrap workflow, not through public registration.

The workflow is separate from Keycloak's master-realm infrastructure administrator account.

### 7.1 Configuration

The bootstrap uses these settings:

- `INITIAL_ADMIN_EMAIL`: email address of the intended initial application administrator.
- `INITIAL_ADMIN_NAME`: display name used when creating a new identity.
- `INITIAL_ADMIN_EXISTING_KEYCLOAK_SUBJECT`: optional exact Keycloak subject to adopt when an existing identity has been explicitly approved.

The initial administrator bootstrap is coordinated through the singleton registration record in the `initial_admin_registration` table. This record is important for serialization and must be preserved.

### 7.2 Bootstrap behavior

The bootstrap workflow distinguishes between an existing application administrator, an explicitly approved existing Keycloak identity, and a newly created Keycloak identity.

1. If an application `ADMIN` already exists, the bootstrap is idempotent. It does not create another administrator or reset an existing password.
2. If `INITIAL_ADMIN_EXISTING_KEYCLOAK_SUBJECT` is supplied, the workflow checks that exact Keycloak subject, verifies the expected email and enabled identity, and adopts it without resetting its password.
3. Otherwise, the workflow creates a new passwordless Keycloak identity and configures the Keycloak-hosted `UPDATE_PASSWORD` action. The user completes password setup through Keycloak.
4. The workflow persists the application administrator as `ADMIN` and `ACTIVE`, synchronizes the username where required, completes the registration record, and records the provisioning audit event.

An incomplete bootstrap for a newly created identity can be resumed according to the registration state so that the setup action can be retried. Existing identity adoption must remain explicit; an identity must not be silently adopted merely because its email happens to match.

### 7.3 Password setup and recovery

- The initial administrator completes password setup through Keycloak's hosted action flow when a new identity is created.
- Authenticated password changes are initiated from the application profile and handled by Keycloak.
- Forgotten-password requests use `/forgot-password` and `POST /api/v1/auth/forgot-password`.
- `/register-admin?transferToken=...` is reserved for accepting a valid Transfer Admin Access invitation. It is not public administrator registration.

### 7.4 Required-action providers

For Keycloak 26.0.7, the realm configuration enables the built-in `VERIFY_EMAIL` and `UPDATE_PASSWORD` required-action providers with their corresponding provider IDs. Their configured defaults are not automatically applied to every user.

The Keycloak bootstrap script reconciles required-action provider registrations through the Keycloak Admin REST API and verifies the provider IDs.

Employee provisioning follows a separate application policy: the administrator verifies email ownership before provisioning the employee. Employees are not required to complete Keycloak `VERIFY_EMAIL` as part of that provisioning workflow, and a forced first-login password change is not required by the current application policy.

### 7.5 Bootstrap security constraints

- Public Keycloak registration must remain disabled.
- Direct Access Grants must remain disabled.
- `INITIAL_ADMIN_EMAIL` must identify the intended initial administrator.
- Existing identity adoption requires an explicitly configured subject and validation.
- The backend service account retains only its required user-management permissions.
- The singleton coordination record in `initial_admin_registration` must be preserved.

## 8. Local Keycloak URLs and OIDC Endpoints

The local configuration uses `/auth` as Keycloak's HTTP relative path.

| Purpose | Local endpoint |
|---|---|
| Browser-facing Keycloak base | `http://localhost:4200/auth` |
| Host-published Keycloak base | `http://localhost:8082/auth` |
| Docker-network Keycloak base | `http://keycloak:8080/auth` |
| Admin Console | `http://localhost:4200/auth/admin` |
| OIDC Discovery | `http://localhost:4200/auth/realms/neuroforge-nexus/.well-known/openid-configuration` |
| Authorization | `http://localhost:4200/auth/realms/neuroforge-nexus/protocol/openid-connect/auth` |
| Token | `http://localhost:4200/auth/realms/neuroforge-nexus/protocol/openid-connect/token` |
| JWKS via browser proxy | `http://localhost:4200/auth/realms/neuroforge-nexus/protocol/openid-connect/certs` |
| Direct JWKS for host backend | `http://localhost:8082/auth/realms/neuroforge-nexus/protocol/openid-connect/certs` |
| Logout | `http://localhost:4200/auth/realms/neuroforge-nexus/protocol/openid-connect/logout` |

The backend's intended local JWT configuration is:

```properties
spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost:4200/auth/realms/neuroforge-nexus
spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:8082/auth/realms/neuroforge-nexus/protocol/openid-connect/certs
```

The corresponding environment variables are:

```dotenv
KEYCLOAK_ISSUER_URI=http://localhost:4200/auth/realms/neuroforge-nexus
KEYCLOAK_JWKS_URI=http://localhost:8082/auth/realms/neuroforge-nexus/protocol/openid-connect/certs
```

These values align with the configured local hostname, `/auth` relative path, Angular proxy, and host-published Keycloak port.

The actual discovery document, token `iss` claim, and endpoint responses can only be confirmed while the services are running. The URLs above describe the intended source configuration; they are not a claim that live endpoints were tested while the environment was stopped.

## 9. Environment and Configuration Files

| File | Responsibility |
|---|---|
| `docker-compose.yml` | Keycloak image, ports, hostname, relative path, database connection, health check, realm import, and bootstrap service |
| `.env.example` | Safe template for local environment variables consumed by the repository |
| `.env` | Private local credentials and environment-specific values; never commit |
| `keycloak/realm-config.json` | Realm, clients, mappers, and related realm configuration |
| `keycloak/bootstrap.sh` | Keycloak-side client and integration bootstrap |
| `keycloak/init-keycloak-schema.sql` | Keycloak PostgreSQL schema initialization |
| `keycloak/email-sender-brevo/` | Custom Keycloak email-sender provider |
| `frontend/src/assets/config.json` | Angular runtime Keycloak and API configuration |
| `frontend/src/proxy.conf.json` | Angular development proxy for `/auth` |
| `backend/src/main/resources/application.yml` | Backend issuer, JWKS, audience, and Keycloak admin client configuration |

The actual `.env` file contains private values and must not be committed or reproduced in documentation. The committed `.env.example` must use nonfunctional placeholders for secrets.

Keycloak container settings such as `KC_HTTP_RELATIVE_PATH`, `KC_HOSTNAME`, and `KC_PROXY_HEADERS` are currently set directly in Docker Compose. They are not independently configurable through `.env` unless Compose is deliberately changed.

## 10. Email Integration

NeuroForge Nexus uses two email-delivery paths with different responsibilities.

### 10.1 Application lifecycle email

The Spring Boot application uses its Brevo integration for application lifecycle notifications and related email workflows.

Relevant settings include:

- `BREVO_API_KEY`
- `BREVO_SENDER_EMAIL`
- `BREVO_SENDER_NAME`
- `BREVO_WEBHOOK_SECRET`

Webhook authentication requires the configured webhook secret.

### 10.2 Keycloak-generated email

Keycloak-generated password setup and password-reset messages use the custom email-sender provider built from:

`keycloak/email-sender-brevo/`

The provider is included in the custom Keycloak image built by Docker Compose. Compose supplies the build argument `KC_SPI_EMAIL_SENDER_PROVIDER_DEFAULT=brevo`, selecting `brevo` as the default email-sender provider.

The Keycloak container receives the Brevo API key and sender settings through its environment.

This path sends Keycloak-generated messages directly through the Brevo Transactional Email API. It is separate from the Spring Boot lifecycle email worker.

Email credentials and a valid sender identity are required for actual delivery. A successful application or container startup alone does not prove that messages can be delivered.

## 11. Security Constraints

The following constraints preserve the intended identity and authorization boundaries.

| Constraint | Required approach |
|---|---|
| Browser must not store confidential credentials | Keep backend client secret server-side |
| User passwords must not pass through Spring Boot | Use Keycloak-hosted authentication and password flows |
| Public registration must not grant application access | Keep public Keycloak registration disabled |
| Direct password grants must not be used | Keep Direct Access Grants disabled |
| Backend service permissions must remain restricted | Use explicit service-account role mappings |
| API tokens must target the correct resource | Validate `neuroforge-api` audience |
| Application roles must not be client-controlled | Resolve authorization from PostgreSQL |
| Existing identity adoption must be explicit | Require the configured Keycloak subject and validation |
| Real local credentials must not enter version control | Keep `.env` untracked and private |
| Keycloak and application email paths must remain distinct | Preserve the separate provider and lifecycle email responsibilities |

## 12. Production Considerations

The configuration described here is for local development. A production deployment must use environment-specific settings and must not reuse local `localhost` URLs.

Before production use, review:

- HTTPS and secure Keycloak hostname configuration.
- Exact allowed web origins and redirect URIs.
- Production-grade secret storage and rotation.
- Confidential client secret management.
- Keycloak database persistence, backups, and network restrictions.
- Brevo sender-domain verification and API credentials.
- Monitoring and operational recovery for identity and email integrations.

The custom Keycloak email-sender provider must be included in the deployed Keycloak image, and the `brevo` provider must be selected in the deployed Keycloak configuration. Supply its API key through a secret store such as Azure Key Vault or an equivalent deployment secret manager.

Do not infer production readiness from the local configuration or from the presence of the provider source code.

## 13. Verification Boundaries

Configuration inspection confirms the intended source settings. It does not prove that every live identity integration is reachable or operational.

The following require a running environment and appropriate test identities to verify:

- Keycloak starts successfully with the imported realm.
- The OIDC discovery document advertises the expected issuer and endpoints.
- Issued access tokens contain the expected issuer and audience.
- The backend retrieves JWKS and validates access tokens.
- The backend confidential client obtains a service-account token and performs its permitted operations.
- Initial administrator setup and password action email work end to end.
- Keycloak password-reset messages are delivered through the custom Brevo provider.
- Application lifecycle notifications and webhook authentication work.
- Existing realm state behaves as expected after a restart with the persistent PostgreSQL volume.

Do not mark an integration as runtime-tested solely because its configuration is present. Record observed runtime verification separately in the milestone verification documentation.

---

## Summary

Keycloak provides centralized identity management and authentication for NeuroForge Nexus. The Angular public client uses Authorization Code Flow with PKCE, while the backend confidential client performs restricted identity-management operations.

The Spring Boot backend and PostgreSQL remain authoritative for application roles, employment status, and business authorization. JWT issuer and audience validation protect the API boundary, while the controlled initial-administrator bootstrap prevents unrestricted administrator registration.

The local `/auth` routing is shared consistently across the Keycloak hostname, Angular runtime configuration, development proxy, and backend issuer/JWKS settings. Keycloak-generated email and application lifecycle email remain separate delivery paths.

---

## Author

Ramalingam Jayavelu  
Java Virtual Intern, Infosys Springboard
