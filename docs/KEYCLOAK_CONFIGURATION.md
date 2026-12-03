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

The initial administrator is provisioned during deployment before the application accepts traffic, rather than through a public web registration flow.

### Bootstrap procedure

**Step 1: Prepare the environment**

Copy `.env.example` to `.env`, replace the example credentials, and configure:
- `INITIAL_ADMIN_EMAIL`: authorized initial administrator email.
- `INITIAL_ADMIN_NAME`: display name when creating a new identity.
- `INITIAL_ADMIN_EXISTING_KEYCLOAK_SUBJECT`: optional explicit subject when adopting an approved existing Keycloak identity. Its password is not reset.

**Step 2: Run the deployment bootstrap job**

Run `scripts/bootstrap-initial-admin.ps1` (invoked automatically before `spring-boot:run` in `scripts/start-backend.ps1`). Under the singleton database lock (`initial_admin_registration` row `1`), the job:
1. Exits idempotently if an `ADMIN` account already exists in PostgreSQL (reconciling `ACTIVE` status if it matches the configured initial administrator, without modifying any password).
2. Otherwise, adopts the exact Keycloak subject in `INITIAL_ADMIN_EXISTING_KEYCLOAK_SUBJECT` (verifying email match and `enabled=true`, preserving its password, and reconciling email verification and stale required actions), or creates a passwordless Keycloak user with an `UPDATE_PASSWORD` action. A newly created identity receives a Keycloak-hosted setup email; the action link expires after 24 hours. An identity marked as an incomplete bootstrap can be reused to resend the action email if a previous attempt was interrupted.
3. Assigns the application administrator identity, synchronizes a newly created Keycloak username, persists the `UserAccount` as `ADMIN` and `ACTIVE`, marks `initial_admin_registration` `COMPLETED`, and writes an `INITIAL_ADMIN_PROVISIONED` audit record.

**Step 3: Normal login and password management**

- The administrator signs in through `/login` via OIDC Authorization Code Flow with PKCE S256.
- Authenticated password changes are initiated from `/profile` using Keycloak's `UPDATE_PASSWORD` action.
- Forgotten-password resets use `/forgot-password` (`POST /api/v1/auth/forgot-password`).
- `/register-admin?transferToken=...` remains exclusively for completing **Transfer Admin Access** invitations.

### Required-action provider representation

For Keycloak 26.0.7, the built-in required-action representations use explicit provider IDs: `VERIFY_EMAIL` has `alias: "VERIFY_EMAIL"` and `providerId: "VERIFY_EMAIL"`; `UPDATE_PASSWORD` has `alias: "UPDATE_PASSWORD"` and `providerId: "UPDATE_PASSWORD"`. In the realm export, both are enabled, have `defaultAction: false`, and use priorities 10 and 20 respectively.

`keycloak/bootstrap.sh` reconciles these registrations through Keycloak's `authentication/register-required-action` Admin REST endpoint and verifies the returned provider IDs.

The Keycloak master-realm bootstrap administrator (`KEYCLOAK_ADMIN`) is an infrastructure operator account. It is not the NeuroForge application administrator and is never used to sign into the application as `ADMIN`.

**Configuration constraints:**

- Public Keycloak registration must remain disabled.
- Direct Access Grants must remain disabled.
- `INITIAL_ADMIN_EMAIL` must match the intended initial administrator identity.
- The backend service account retains only the configured `manage-users` and `view-users` realm-management roles.
- The singleton coordination row in `initial_admin_registration` must be preserved in PostgreSQL for admin role-change and transfer serialization.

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
- `NOTICE_TIMER_CLIENT_SECRET`
- `BREVO_API_KEY`
- `BREVO_SENDER_EMAIL`
- `BREVO_SENDER_NAME`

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
- The Keycloak 26.0.7 `EmailSenderProvider` module in `keycloak/email-sender-brevo/` sends Keycloak-generated verification and password-reset content directly to the Brevo Transactional Email REST API. Configure Keycloak's default email-sender provider as `brevo`; the current Compose configuration does not yet select it. Do not configure SMTP or relay these messages through the Spring EmailService.
- Configure the Brevo API key through Azure Key Vault or an equivalent secret store in production, and use a sender identity verified in Brevo.
- Keycloak database persistence and backup.
- Production database credentials and network restrictions.
- Appropriate operational monitoring.

The provider module's tests use a local HTTP stub; no live Keycloak or Brevo integration was verified as part of this source change. The provider does not currently persist Brevo message IDs or reconcile Keycloak email webhook events. Local `.env.example` values must never be reused as production credentials.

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

---

## Author
Ramalingam Jayavelu
Java Virtual Intern, Infosys Springboard
