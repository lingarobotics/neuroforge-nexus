# Milestone One Architecture

## 1. Architectural overview

Milestone One uses a layered web-application architecture. Angular provides the user interface, Spring Boot owns application workflows and authorization decisions, PostgreSQL stores application state, and Keycloak owns authentication and identity-level credential operations.

```mermaid
flowchart LR
    U[User / Browser] --> FE[Angular 20]
    FE -->|OIDC Authorization Code + PKCE| KC[Keycloak 26.0.7]
    FE -->|Bearer JWT| BE[Spring Boot API]
    BE -->|Validate signature, issuer, audience| KC
    BE -->|Resolve subject, role and employment state| DB[(PostgreSQL 16)]
    BE -->|Application lifecycle email| MAIL[Brevo REST API]
    KC -->|Hosted credential/action email| KMAIL[Keycloak Brevo Email SPI]
    TIMER[Azure termination timer] -->|Secured internal request| BE
```

The diagram represents logical responsibilities and integration paths. It does not assert that every external integration has been deployed or independently verified in a production environment.

## 2. Frontend: Angular 20

The Angular application is responsible for:

- Rendering login, dashboard, profile, employee-management, resignation and project-management interfaces.
- Starting the OpenID Connect login flow.
- Handling the authorization callback and authenticated browser session.
- Attaching access tokens to protected API requests.
- Presenting controls according to the user's application context.

The frontend is not an authorization authority. Hiding a button or restricting a route is not a substitute for backend authorization.

### 2.1 Keycloak application-origin path

The development setup exposes Keycloak through the Angular application origin under `/auth`:

- Keycloak relative path: `/auth`.
- Keycloak hostname: `http://localhost:4200/auth`.
- Angular development proxy: `/auth` forwards to `http://localhost:8082` without rewriting the path.
- Frontend Keycloak URL: `http://localhost:4200/auth`.

This allows the browser to use the application-origin Keycloak URL while Keycloak remains the identity provider and credential owner.

## 3. Backend: Spring Boot

The backend owns application business logic and protected API operations, including:

- Resolving the authenticated Keycloak subject to a PostgreSQL application user.
- Loading application role and employment status from PostgreSQL.
- Enforcing role-based and resource-based authorization.
- Provisioning employees and managing application roles.
- Managing administrator transfers.
- Processing resignation, notice-period and termination workflows.
- Managing projects and project memberships.
- Writing audit records and notification/deactivation outbox events.
- Coordinating application email delivery and recovery.

The backend validates JWT signature, issuer and audience. The configured application audience is `neuroforge-api`. The backend does not use a frontend-supplied role as authorization evidence.

## 4. Identity provider: Keycloak 26.0.7

Keycloak is responsible for:

- Authenticating users.
- Issuing OIDC tokens.
- Hosting the login and credential-action pages.
- Handling password setup and password-reset actions.
- Managing identity-level account operations required by the application.
- Sending Keycloak-originated action emails through its configured Brevo email-sender provider.

The browser uses Authorization Code Flow with PKCE S256. Direct Access Grants remain disabled. The application must not send user passwords through Angular to the Spring Boot API.

Keycloak identity records and PostgreSQL application-user records serve different purposes. Keycloak establishes the authenticated identity; PostgreSQL supplies the application role and employment state used by the backend.

## 5. Application database: PostgreSQL 16

PostgreSQL is the application source of truth for:

- Application users and their role assignments.
- Employment status and related lifecycle dates.
- Initial administrator bootstrap ownership/registration state.
- Administrator-transfer requests and token metadata.
- Resignation requests and review information.
- Projects and project memberships.
- Audit records.
- Email-delivery logs and lifecycle email outbox records.
- Keycloak deactivation outbox/retry state.

Database migrations establish and evolve the schema. Existing data and migrations must be preserved; milestone documentation does not authorize database resets or destructive identity reconciliation.

## 6. Trust boundaries and authority

| Concern | Authority | Not authoritative |
|---|---|---|
| Authentication | Keycloak | Angular form state |
| Token validity | Backend JWT validation against configured Keycloak issuer/JWKS and audience | Frontend route state |
| Application role | PostgreSQL | Requested login role or untrusted token role claim |
| Employment status | PostgreSQL | Client-side account state |
| Project access | Backend authorization using ownership/membership and employment state | Frontend visibility alone |
| Password setup/reset | Keycloak-hosted action flow | Spring Boot password handling |
| Notification delivery state | Application delivery records reconciled with provider events | Merely enqueueing an email |

## 7. Authentication and API request flow

1. A user starts login from the NeuroForge Nexus frontend.
2. Angular redirects the browser to the Keycloak-hosted login experience using OIDC Authorization Code Flow with PKCE S256.
3. Keycloak authenticates the user and returns the authorization response.
4. Angular completes the OIDC callback and obtains the access token.
5. Angular sends the token to protected Spring Boot endpoints as a bearer token.
6. Spring Boot validates the JWT signature, issuer and `neuroforge-api` audience.
7. The backend resolves the token subject to the corresponding PostgreSQL application user.
8. The backend loads the user's application role and employment status from PostgreSQL.
9. Backend authorization checks decide whether the requested operation is permitted.

A requested role during login is not proof of the user's actual role.

## 8. Email architecture

Milestone One has two distinct email paths.

### 8.1 Keycloak-originated action emails

Keycloak sends identity and credential-action emails, such as password setup and password reset. The configured Keycloak Brevo email-sender SPI integrates Keycloak with Brevo.

### 8.2 Application lifecycle emails

Spring Boot produces application notifications for business events. Lifecycle events are recorded through the application outbox and delivered by the email worker through the Brevo REST provider. Delivery logs and provider webhook reconciliation support delivery-state updates and recovery.

The two paths have different producers and responsibilities. A successful application lifecycle email does not prove that a Keycloak password-reset email works, and vice versa.

## 9. Scheduled termination integration

The scheduled termination path separates scheduling from business rules:

1. An Azure timer/function component obtains the required service identity/token.
2. It calls the secured internal backend termination endpoint.
3. The backend evaluates due notice periods using its configured notice-period policy.
4. The backend performs termination and records the resulting application events.

The developer confirmed that scheduled termination worked locally. The Azure timer integration itself remains untested, so deployment, trigger configuration, service authentication and timer-to-backend execution must not be described as verified.

## 10. Main data ownership

| Data | Primary owner |
|---|---|
| Credentials and authenticated identity | Keycloak |
| Application user, role and employment status | PostgreSQL |
| Resignation request and review | PostgreSQL |
| Project and membership | PostgreSQL |
| Audit history | PostgreSQL |
| Lifecycle email event and delivery log | PostgreSQL, reconciled with Brevo |
| Deactivation retry state | PostgreSQL, coordinated with Keycloak |
| Timer schedule and invocation | Azure timer/function configuration |

## 11. Operational boundaries

- Do not enable Keycloak Direct Access Grants to simplify login.
- Do not pass plaintext passwords through the Spring Boot API.
- Do not treat Keycloak role claims or frontend-selected roles as the application role source of truth.
- Do not remove or recreate Keycloak users as a routine repair for application-state mismatches.
- Do not reset PostgreSQL volumes or migrations to resolve workflow issues.
- Treat external provider acceptance, delivery confirmation and application-level completion as separate states.
- Treat source-code presence, automated test inventory and local runtime verification as separate forms of evidence.

---

## Author
Ramalingam Jayavelu
Java Virtual Intern, Infosys Springboard
