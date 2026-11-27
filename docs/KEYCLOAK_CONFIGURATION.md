# Keycloak Configuration

**Project:** NeuroForge Nexus  
**Milestone:** 01  
**Component:** Identity and Authentication  
**Identity Provider:** Keycloak 26.0.7  
**Configuration Source:** `keycloak/realm-config.json`

---

## 1. Purpose

NeuroForge Nexus uses Keycloak as its centralized identity provider.

Its responsibility is to manage user identities, credentials and authentication. Application-specific authorization, including employee roles and employment eligibility, remains the responsibility of the Spring Boot backend and PostgreSQL.

This separation establishes two distinct responsibilities:

| Component | Responsibility |
|---|---|
| Keycloak | User identity, password management and authentication |
| Spring Boot + PostgreSQL | Application roles, employment status and authorization |

Keycloak establishes who the user is. The application determines what that user is permitted to do.

## 2. Keycloak Infrastructure

The local Docker Compose stack includes Keycloak and imports the realm configuration from:

`keycloak/realm-config.json`

The realm is named:

`neuroforge-nexus`

Keycloak is exposed locally at:

`http://localhost:8082`

The realm issuer is:

`http://localhost:8082/realms/neuroforge-nexus`

The realm configuration is imported during the initial Keycloak data initialization.

**Important:** Realm import is an initialization operation. Changes to the JSON configuration should not be assumed to overwrite an already initialized persistent Keycloak database automatically.

## 3. Client Architecture

Two separate Keycloak clients are configured for different responsibilities.

| Client | Client type | Responsibility |
|---|---|---|
| `neuroforge-client` | Public | Angular authentication |
| `neuroforge-backend` | Confidential | Backend-to-Keycloak user management |

### 3.1 Angular public client

The Angular application uses `neuroforge-client`.

Its authentication configuration uses:

- OpenID Connect Authorization Code Flow.
- PKCE with S256.
- Disabled implicit flow.
- Disabled Direct Access Grants.

The client is public because the browser application cannot securely store a confidential client secret.

The application redirects users to Keycloak for authentication. Password entry and credential verification remain within Keycloak.

**Why Authorization Code Flow with PKCE?**

The browser is not a trusted environment for storing confidential credentials. PKCE protects the authorization-code exchange without requiring the Angular application to possess a client secret.

This keeps credential handling outside the frontend application.

### 3.2 Backend confidential client

The Spring Boot backend uses `neuroforge-backend`.

Its responsibility is to perform authorized operations against Keycloak, particularly employee identity provisioning.

The client uses:

- Confidential client authentication.
- Client Credentials Flow.
- Service account permissions.

The client secret is supplied through:

`KEYCLOAK_ADMIN_CLIENT_SECRET`

The Docker Compose bootstrap uses this environment variable when configuring the confidential client.

The backend obtains a service-account access token before performing permitted user-management operations.

**Security constraint:** The confidential client secret must never be exposed to Angular, included in frontend build artifacts or committed as a real secret to Git.

## 4. Service Account Permissions

The backend service account requires permissions to create and inspect employee identities.

The configured Keycloak client roles are:

| Role | Purpose |
|---|---|
| `manage-users` | Manage user identities |
| `view-users` | View user information |

The bootstrap process adds these roles to the confidential client's scope mappings.

This is necessary because `fullScopeAllowed` is disabled for the client.

### Why not enable full scope?

Enabling full scope would grant broader access than the backend's actual provisioning responsibilities require.

Instead, the implementation explicitly maps the required permissions.

This follows the principle of least privilege: the service account should receive the permissions needed for its operations, not unrestricted administrative authority.

## 5. Access Token Audience Validation

The Angular public client uses a custom audience mapper to add:

`neuroforge-api`

to its access tokens.

The Spring Boot backend validates that the received token is intended for the NeuroForge API.

The backend validates:

- JWT signature.
- Issuer.
- Expiration.
- Required subject claim.
- Required email claim.
- Exact configured API audience.

The expected audience is `neuroforge-api`.

### Audience versus authorized party

The implementation distinguishes between:

- `aud`: identifies the intended token audience.
- `azp`: identifies the authorized party associated with the token.

The backend does not treat `azp` as a substitute for audience validation.

**Why is this important?**

A valid token issued by the expected identity provider is not automatically valid for every application. Audience validation ensures that the token is intended for the API receiving it.

## 6. Application Authorization Boundary

Keycloak authenticates users, but it does not determine their NeuroForge Nexus application roles.

Application roles and employment status are maintained in PostgreSQL.

The backend resolves the authenticated Keycloak subject against the application's employee records and checks the corresponding authorization information for protected operations.

The application does not use Keycloak role claims as its authorization authority.

### Role selection during login

The unified login interface includes a requested application role.

That selection is not trusted as proof of authorization.

The backend compares the requested role against the role associated with the authenticated subject in PostgreSQL.

For example, selecting `ADMIN` does not grant administrator access to a user whose database role is `DEVELOPER`.

The database remains authoritative.

**Architectural decision:** Identity-provider authentication and application-level authorization are deliberately separated to prevent client-side role selection or identity-provider role claims from independently granting application privileges.

## 7. Initial Administrator Bootstrap

The initial administrator is established through a controlled registration process.

The application exposes:

`http://localhost:4200/register-admin`

This endpoint is intended for the one-time initial administrator bootstrap, not unrestricted public registration.

### Bootstrap procedure

**Step 1: Prepare the environment**

Copy `.env.example` to `.env`, replace the example credentials and start the Docker Compose stack.

**Step 2: Create the initial Keycloak identity**

Open:

`http://localhost:8082/admin`

Create the initial user using the exact email configured in `INITIAL_ADMIN_EMAIL`.

For the local setup, verify the email and establish a password through the Keycloak Admin Console.

**Step 3: Start application registration**

Open:

`http://localhost:4200/register-admin`

Enter the configured email and authenticate through Keycloak.

**Step 4: Validate and claim administrator registration**

The backend:

1. Validates the authenticated token.
2. Checks the signed-in email against `INITIAL_ADMIN_EMAIL`.
3. Checks the existing administrator registration state.
4. Atomically claims the one-time registration record in PostgreSQL.
5. Creates the application administrator account.

Once the registration state is completed, another user cannot claim the initial administrator role through this endpoint.

### Why is this process restricted?

Administrator access provides authority over employee provisioning and application management.

Allowing unrestricted registration or role self-selection would expose the application to unauthorized privilege assignment.

The initial administrator is therefore established through an explicitly configured identity and a one-time backend-controlled registration operation.

**Configuration constraints:**

- Public Keycloak registration must remain disabled.
- Direct Access Grants must remain disabled.
- `INITIAL_ADMIN_EMAIL` must match the intended initial administrator identity.
- The one-time registration state must be preserved in PostgreSQL.

## 8. Local Keycloak Endpoints

The following endpoints are available in the local development environment.

| Purpose | Endpoint |
|---|---|
| Admin Console | `http://localhost:8082/admin` |
| OIDC Discovery | `http://localhost:8082/realms/neuroforge-nexus/.well-known/openid-configuration` |
| JWKS | `http://localhost:8082/realms/neuroforge-nexus/protocol/openid-connect/certs` |
| Authorization | `http://localhost:8082/realms/neuroforge-nexus/protocol/openid-connect/auth` |
| Token | `http://localhost:8082/realms/neuroforge-nexus/protocol/openid-connect/token` |

### OIDC Discovery

The discovery endpoint publishes the realm's OpenID Connect configuration, including its authorization, token and key endpoints.

### JWKS

The JSON Web Key Set endpoint exposes the public keys used by the backend to validate signed access tokens.

The Spring Boot resource server uses the configured issuer and token-validation configuration to validate incoming JWTs.

## 9. Configuration and Security Constraints

The following configuration rules are important for maintaining the intended security boundary.

| Constraint | Required approach |
|---|---|
| Angular must not store confidential credentials | Keep the backend client secret server-side |
| User passwords must not enter Angular | Use Keycloak-hosted authentication |
| Public registration must not grant application access | Keep public registration disabled |
| Direct password grants must not be used | Keep Direct Access Grants disabled |
| Backend permissions must remain restricted | Use explicit service-account scope mappings |
| API tokens must target the correct resource | Validate the `neuroforge-api` audience |
| Application roles must not be client-controlled | Resolve authorization from PostgreSQL |
| Local credentials must not enter version control | Keep real `.env` values out of Git |

### Environment variables

The local configuration depends on environment variables, including:

- `KEYCLOAK_ADMIN_PASSWORD`
- `KEYCLOAK_ADMIN_CLIENT_SECRET`
- `INITIAL_ADMIN_EMAIL`

The actual `.env` file contains local credentials and must not be committed.

The committed `.env.example` should contain placeholders or development-only example values, never production credentials.

## 10. Production Considerations

The current configuration is intended for local development.

A production deployment must replace local HTTP endpoints with TLS-enabled deployment URLs.

The following must be reviewed before production use:

- HTTPS and secure hostname configuration.
- Exact allowed web origins and redirect URIs.
- Production-grade secrets management.
- Confidential client secret rotation.
- SMTP configuration for email verification and password recovery.
- Keycloak database persistence and backup.
- Production database credentials and network restrictions.
- Appropriate operational monitoring.

Local `.env.example` values must never be reused as production credentials.

---

## Summary

The Keycloak integration establishes a centralized authentication layer for NeuroForge Nexus while preserving application authorization within the backend and PostgreSQL.

The two-client architecture separates browser authentication from backend identity management. PKCE protects the browser authentication flow, the confidential service client enables controlled employee provisioning, and explicit service-account permissions restrict backend access.

The one-time administrator bootstrap prevents unrestricted administrator registration, while audience validation and database-backed authorization establish the boundary between authenticated identity and application privileges.

Keycloak is therefore the identity authority, while NeuroForge Nexus remains the authority for its own application roles, employment records and business permissions.

---

## Author

**Ramalingam Jayavelu**  
Java Virtual Intern, Infosys Springboard

[contact@linga.engineer](mailto:contact@linga.engineer)

---

**NeuroForge Nexus**  
Software Delivery Coordination Platform