# Milestone One: Identity, Access and Employee Management

**Project:** NeuroForge Nexus  
**Milestone:** 01  
**Document Type:** Current Implementation Record  
**Status:** Implementation verified by targeted local checks; external workflow and production acceptance remain pending
**Technology:** Angular 20, Java 25, Spring Boot, PostgreSQL, Keycloak 26.0.7

---

## 1. Milestone Overview

Milestone One establishes the identity, authentication, application authorization and employee-management foundation of NeuroForge Nexus.

The primary objective is to establish a controlled environment in which users can authenticate through a centralized identity provider, while the application independently determines their permissions and employment eligibility.

The milestone introduces:

- Centralized authentication through Keycloak.
- A unified login interface.
- Deployment-time initial administrator bootstrap and invitation-validated administrator transfer.
- Administrator-controlled employee provisioning.
- PostgreSQL-backed application roles and employment status.
- Employee profile and dashboard views.
- Employment lifecycle management.
- Foundational project management and membership workflows.

The design deliberately separates identity management from application authorization.

## 2. System Architecture

The implementation uses four principal components.

| Component | Responsibility |
|---|---|
| Angular 20 | User interface, navigation and authentication initiation |
| Spring Boot | REST APIs, business logic, validation and authorization |
| PostgreSQL | Application accounts, roles, employment status, projects and audit records |
| Keycloak | Identity creation, credential management, OIDC authentication and token issuance |

### Authentication and authorization flow

```text
                 User
                   |
                   v
             Angular 20
              Login UI
                   |
                   v
                Keycloak
             OIDC + PKCE
                   |
                   v
             Access Token
                 (JWT)
                   |
                   v
             Spring Boot
              API Layer
                   |
                   v
           JWT Validation
                   |
                   v
              PostgreSQL
        Application Authorization
                   |
                   v
            API Response
```

Keycloak establishes the identity of the authenticated user. Spring Boot validates the token and then retrieves the corresponding application account from PostgreSQL.

PostgreSQL is authoritative for application roles and employment status. Keycloak role claims are not used as the application's authorization authority.

This ensures that authentication and authorization remain separate responsibilities.

## 3. Unified Login

### Implementation

A unified login interface is provided through the Angular application.

The login interface accepts:

- Login ID or email.
- Requested application role.

The application redirects the user to the Keycloak-hosted authentication page. The credentials are entered on the identity provider's page rather than being handled directly by the Angular application.

The configured authentication mechanism is OpenID Connect Authorization Code Flow with PKCE using S256.

### Why a unified login?

Different application roles do not require separate authentication systems or separate login interfaces.

A single entry point provides:

- Consistent authentication experience.
- Centralized credential management.
- Reduced duplication of login logic.
- One identity provider for all application users.

### Why is the selected role not trusted?

The role selected on the login screen is only a requested-role hint.

It is not an authorization decision.

After authentication, the backend resolves the user's Keycloak subject against PostgreSQL and obtains the actual application role.

The requested role is compared with the database role. The backend does not grant privileges based on the frontend selection or Keycloak role claims.

**Trade-off:** The user receives a simple role-aware login experience without allowing the client to decide its own privileges.

## 4. Initial Administrator Bootstrap and Administrator Transfer

### Implementation

The initial application administrator is provisioned during deployment through `scripts/bootstrap-initial-admin.ps1`, before normal backend traffic is served. There is no public initial-administrator or employee self-registration route.

The bootstrap uses `INITIAL_ADMIN_EMAIL` and `INITIAL_ADMIN_NAME`. A newly created Keycloak identity has no password and receives a Keycloak-hosted `UPDATE_PASSWORD` action email. An explicitly configured existing Keycloak subject may be adopted without resetting its password.

Subsequent administrator changes use the separate invitation-validated `/register-admin?transferToken=...` workflow:

1. An active administrator creates a transfer invitation for a specific recipient email. The invitation expires after 24 hours; the current administrator remains unchanged while it is pending.
2. The recipient opens the invitation and submits their name and invited email to `/api/v1/auth/admin-transfer-registration`. Spring validates the invitation and provisions a new passwordless Keycloak identity only when needed.
3. For a new identity, Keycloak sends an `UPDATE_PASSWORD` setup email. Its action link cannot outlive the transfer invitation and returns to `/register-admin?transferToken=...`. Existing identities are directed to sign in instead.
4. After Keycloak authentication, the backend validates the invitation, recipient email, active identity and current administrator, then atomically promotes the recipient and moves the previous administrator to `DEVELOPER`.

### Why is administrator access not exposed through public registration?

The administrator role carries authority over employee provisioning and application management.

Allowing anyone to select `ADMIN` during registration would create an unnecessary privilege-escalation risk.

The implementation therefore uses:

- Disabled public Keycloak registration.
- Disabled Direct Access Grants.
- A configured initial administrator email.
- Deployment-time bootstrap and a singleton PostgreSQL coordination row.
- A recipient-specific, expiring invitation for administrator transfers.

Administrator access is established through deployment bootstrap or an invitation-validated transfer, never through an employee self-registration form.

**Trade-off:** Initial setup requires administrative preparation, but the application avoids exposing unrestricted administrator registration.

## 5. Administrator-Controlled Employee Provisioning

### Implementation

Employee provisioning is available through the Employee Management module.

Only an authenticated application administrator can access the employee provisioning API.

The administrator supplies:

- Employee name.
- Employee email.
- Application role.

The backend then performs the provisioning workflow:

1. Checks whether the email already exists in the application.
2. Requests Keycloak to create the employee identity through the confidential backend service client.
3. Creates the employee account in PostgreSQL.
4. Assigns the selected application role.
5. Assigns an application-generated User ID.
6. Records the provisioning action in the audit log.

The implementation supports the following application roles:

| Role | Application role identifier |
|---|---|
| Administrator | `ADMIN` |
| Project Manager | `PROJECT_MANAGER` |
| Developer | `DEVELOPER` |
| Tester | `TESTER` |
| DevOps Engineer | `DEVOPS_ENGINEER` |

### Which account creation workflows are supported?

Administrators provision employees and select their application role. Password setup remains a separate, explicit administrator action: Keycloak emails an `UPDATE_PASSWORD` link, and the employee enters the password on the Keycloak-hosted page.

Public employee self-registration is not supported. The only public registration-related endpoint is the invitation-validated administrator-transfer workflow; it cannot create ordinary employees or grant administrator access without a valid transfer.

Employee accounts do not require Keycloak email verification. No password is submitted to Spring Boot, and provisioning alone does not trigger a setup email. Password-reset emails remain a separate workflow.

### Important distinction: Identity creation versus credential activation

Employee provisioning creates the passwordless Keycloak identity and PostgreSQL application account. An administrator must explicitly request the Keycloak-hosted password setup email. Reissuing sends another setup link; it does not reset an existing password unless the recipient completes the Keycloak action.

Realm-wide Keycloak email verification remains disabled. The Keycloak Brevo REST `EmailSenderProvider` is selected by the Compose configuration for Keycloak password setup and recovery messages. Application lifecycle notifications and administrator-transfer invitations use the Spring EmailService and Brevo Transactional Email REST API. SMTP is not used. Existing realm settings are reconciled by rerunning `docker compose run --rm keycloak-bootstrap`.

Lifecycle messages are queued with the employment transition and delivered asynchronously. Brevo's successful response is recorded as `ACCEPTED`, not final delivery. Configure the Brevo transactional webhook with an `X-Brevo-Webhook-Key` header matching `BREVO_WEBHOOK_SECRET` to record delivery/bounce events; webhook events are authenticated and deduplicated.

## 6. Employment Lifecycle Management

### Implementation

Employee employment status is maintained in PostgreSQL.

The implementation defines three employment states:

- `ACTIVE`
- `IN_NOTICE_PERIOD`
- `TERMINATED`

The supported transitions are:

```text
       ACTIVE
          |
          | Employment status change
          v
   IN_NOTICE_PERIOD
          |
          | Employment ends
          v
     TERMINATED
```

The backend explicitly validates the permitted transitions.

Invalid or backward transitions are rejected.

### Why introduce a notice period?

An employee's employment lifecycle does not necessarily end immediately when resignation or departure is initiated.

The notice period represents the intermediate state between active employment and completed separation.

It provides a distinct business state that can be recorded and managed instead of treating every departure as an immediate deletion or deactivation.

### Current access behavior

There is an important implementation detail in the current source code.

`AccessService.currentUser()` resolves the account from PostgreSQL and denies it only when employment status is `TERMINATED`.

Consequently:

- `ACTIVE`: The account is eligible for protected application access.
- `IN_NOTICE_PERIOD`: The account remains eligible for protected application access under the existing PostgreSQL-backed role policy.
- `TERMINATED`: Protected application API access is denied, including requests using previously issued JWTs.

The notice-period transition does not itself revoke application access. Termination changes the database status before the next protected API request is authorized.

### Final employment transition and identity deactivation

An employee submits a resignation request; an administrator approves it to transition `ACTIVE` to `IN_NOTICE_PERIOD`. The expected last day is calculated using `NOTICE_PERIOD_DAYS` (default 90) calendar days in `Asia/Kolkata`. Azure Functions invokes the secured backend eligibility endpoint daily; the backend performs the transition when the cutoff is reached and catches up after missed runs.

When an employee transitions to `TERMINATED`:

1. The employment status is updated in PostgreSQL.
2. A Keycloak deactivation event is added to the deactivation outbox.
3. The scheduled worker processes pending events.
4. The worker requests Keycloak account deactivation.
5. Failed attempts are retained and retried according to the configured retry policy.
6. Events that exhaust their retry limit are marked `FAILED`.
7. Administrators can request a retry for failed deactivation events.

This design separates the application employment-status transaction from the external Keycloak operation.

It avoids relying on a single synchronous identity-provider request to complete the employment transition.

### Record retention

Employee records are not deleted when employment ends.

The application retains employee records and audit history, preserving the relationship between past organizational activity and the employee account.

## 7. Employee Profile and Dashboard

### Dashboard

The authenticated dashboard provides navigation to:

- User profile.
- Assigned projects.
- Project management.
- Employee management, where applicable.

The dashboard provides a role-oriented entry point into the application.

### Employee profile

The current profile view displays:

- Application User ID.
- Keycloak Subject ID.
- Full name.
- Email.
- Application role.
- Employment status.

The profile information is derived from the authenticated application session.

The current profile component is a display-oriented implementation. A complete self-service profile-editing workflow is not implemented in this source snapshot.

## 8. Project Management Foundation

Although the primary focus of Milestone One is identity and employee management, the current source also contains foundational project-management functionality.

Implemented operations include:

- Listing projects.
- Creating projects.
- Updating project information.
- Archiving and reactivating projects.
- Assigning employees to projects.
- Viewing project membership.
- Ending project membership.

### Project ownership and access

Administrators can manage projects across the application.

Project managers can manage projects they own.

Project membership is maintained independently from employment status.

The database stores assignment history, including assignment and end timestamps.

Ending a project membership does not change the employee's employment status.

Similarly, changing an employee's employment status is a separate operation from managing project membership.

## 9. Security and Engineering Constraints

The following constraints influenced the implementation.

| Constraint | Implementation decision |
|---|---|
| Credentials must not be handled by the Angular application | Keycloak-hosted authentication |
| Client-side role selection must not grant privileges | PostgreSQL-backed authorization |
| Public users must not create administrator accounts | One-time administrator bootstrap |
| Employee identities must be organizationally controlled | Administrator-only provisioning |
| Backend identity-provider access must remain confidential | Separate confidential Keycloak service client |
| Application and identity data have different responsibilities | Separate PostgreSQL schemas |
| External identity-provider operations can fail | Retryable deactivation outbox |
| Employment history must remain traceable | Retained employee records and audit logs |
| Project membership must not define employment | Independent membership lifecycle |

### Authentication configuration

The Keycloak realm configuration includes:

- Authorization Code Flow.
- PKCE S256.
- Disabled implicit flow.
- Disabled Direct Access Grants.
- Disabled public registration.
- A public Angular client.
- A confidential backend service client.
- An API audience mapper.

The Spring Boot resource server validates the JWT signature, issuer, required identity claims and configured API audience.

### Database separation

The PostgreSQL database uses separate schemas for application data and Keycloak identity-provider data.

The application schema contains business records, while Keycloak manages its own identity-related persistence.

This separation prevents the application from treating identity-provider records as its business data model.

## 10. Implemented Functionality and Verification Status

This section distinguishes implementation present in the current source from behavior verified by tests or a running integration environment. The original 36-criterion specification was not present in the repository snapshot, so this section only assesses requirements explicitly available in the project and task instructions.

### Implemented in source; not all integration/runtime verified

- [x] Angular unified login interface.
- [x] Keycloak OIDC integration.
- [x] Authorization Code Flow with PKCE S256 configuration.
- [x] Backend JWT validation.
- [x] PostgreSQL-backed application authorization.
- [x] Deployment-time initial administrator bootstrap and invitation-validated administrator transfer.
- [x] Administrator-only employee provisioning endpoint.
- [x] Keycloak employee identity creation through the backend service client.
- [x] Application employee record creation.
- [x] Application-generated employee User IDs.
- [x] Employee listing and profile display.
- [x] Employment status transition validation.
- [x] Employee resignation request and administrator approval workflow.
- [x] `ACTIVE`, `IN_NOTICE_PERIOD`, and `TERMINATED` employment states.
- [x] Configurable `NOTICE_PERIOD_DAYS` calendar calculation in `Asia/Kolkata`.
- [x] Azure Function timer and secured due-termination endpoint.
- [x] Immediate and due-date termination through the same backend workflow.
- [x] Lifecycle notification outbox, Brevo REST delivery, tracking, retries and webhook event deduplication.
- [x] Keycloak Brevo `EmailSenderProvider` module and local image build configuration.
- [x] Final employment transition and deactivation outbox.
- [x] Scheduled Keycloak deactivation worker with retry handling.
- [x] Audit logging for key employee operations.
- [x] Project creation and management foundation.
- [x] Project membership assignment and history.

### Incomplete or not verified in an integration environment

#### 1. Employee activation email

The source creates employee identities but does not automatically send credentials.

The custom Keycloak 26.0.7 EmailSenderProvider sends directly to Brevo REST when selected. Email verification is disabled by policy. The current Compose configuration does not select the provider as Keycloak's default, so password-reset email delivery is not established. Explicit Admin credential delivery uses the Spring EmailService.

**Not verified:** Configure API keys and a verified sender, then verify the complete employee activation journey in a non-production environment. No external email was sent during this implementation.

#### 2. Forgot password

The Keycloak realm enables the password-reset capability through `resetPasswordAllowed`.

However, enabling the feature in configuration does not prove that the email-based reset workflow is operational.

**Not verified:** Verify the complete forgot-password process, including the reset link and successful password update, against a running Keycloak and Brevo configuration.

#### 3. Employee first-time login

An employee identity can be created, but the complete first-time login experience has not been established merely by creating the account.

**Not verified:** Exercise administrator provisioning and Keycloak-hosted password setup against a running Keycloak/Brevo environment, then verify first login and application session creation. Public employee self-registration is unavailable; no external email was sent during source verification.

#### 4. End-to-end employee provisioning verification

The backend contains the provisioning workflow and the frontend contains the provisioning form.

The complete operation must be verified against a running Keycloak and PostgreSQL environment, including failure handling and cleanup.

#### 5. Notice-period access policy

The backend authorizes users whose employment status is not `TERMINATED`.

**Implemented:** `IN_NOTICE_PERIOD` employees retain access under the existing PostgreSQL-backed role policy. `TERMINATED` employees are denied on subsequent protected API requests, including requests using previously issued JWTs.

#### 6. Profile management

The current profile view displays authenticated account information.

**Remaining work:** Implement and verify any required profile-editing operations and their authorization rules.

#### 7. Production deployment hardening

The source includes a Bicep template for the timer Function App, but cloud deployment, resource provisioning and production configuration were not performed.

The Bicep template now uses a dedicated user-assigned identity for Azure Functions storage access and a Key Vault reference for the scheduler secret. The timer rejects non-HTTPS and credential-bearing endpoint URLs. The Bicep template compiled successfully without deployment.

**Not verified:** Configure the existing RBAC-enabled Key Vault and secret, deploy the template, verify role assignments and reference resolution in Azure, use secure hostnames and production database operations, package the Function with Azure Functions Core Tools, verify provider selection in the deployed Keycloak image, and exercise timer connectivity and operational monitoring.

### Verification completed for this source snapshot

- Backend Maven tests: 68 passed.
- Frontend tests: 18 passed and the production build passed in the prior direct validation run.
- Frontend runtime validation plan: a prior replay passed all 3 assertions, including browser-style navigation to the admin-registration callback route. The latest replay passed the route assertion but the build and test assertions stopped with Node.js out-of-memory errors; no application failure was established by that run.
- Keycloak Brevo provider tests: 4 passed using a local HTTP stub; no live Brevo request was made.
- Notice timer tests: 6 passed.
- Bicep compilation and Docker Compose configuration validation passed; no Azure deployment was performed.
- Flyway V1–V6 were replayed successfully against a disposable, network-isolated PostgreSQL 16 instance. The legacy employment-status conversion, inactive-admin demotion, and valid/invalid status checks passed.
- The live database's read-only Flyway history query in the configured `neuroforge` schema confirmed V1–V6 as successful.
- The live Keycloak bootstrap was run twice. Admin REST and read-only database checks confirmed `VERIFY_EMAIL` and `UPDATE_PASSWORD` have matching uppercase aliases/provider IDs, are enabled, are not default actions, and have priorities 10 and 20. No direct SQL updates were made.
- The configured frontend callback URL returned HTTP 200 with a browser `Accept: text/html` header.

### Not verified or intentionally not exercised

- No registration email was sent, no user was created, and no live end-to-end administrator activation was attempted. Real email delivery depends on selecting the custom Keycloak Brevo provider and supplying a verified sender/API configuration.
- Live Azure deployment, Function packaging with Azure Functions Core Tools, production configuration, and operational monitoring were not verified.
- The repository snapshot does not contain the referenced 36-criterion acceptance specification; no claim is made that an unavailable checklist has passed.

## 11. Milestone One Assessment

Milestone One establishes the foundational identity and access-control model for NeuroForge Nexus.

The most important architectural decision is the separation between:

1. Identity authentication through Keycloak.
2. Application authorization through PostgreSQL.
3. Organizational employee lifecycle management through the application backend.

The implementation also establishes a controlled administrator bootstrap, administrator-driven employee provisioning and a defined employment lifecycle.

Local builds, automated tests, migration checks, and Keycloak provider reconciliation have been verified as recorded above, but the latest frontend plan replay was blocked by host memory pressure and the milestone is not verified end to end. In particular, real Brevo delivery, a live initial-administrator activation, and Azure deployment remain unverified. Do not treat compilation or unit tests as proof of those external workflows or production behavior.

Brevo acceptance is recorded separately from final delivery. Lifecycle email failures are retained and retryable; they do not reverse employment transitions. The sender identity must be verified in Brevo before delivery can be relied on.

---

## Author

**Ramalingam Jayavelu**  
Java Virtual Intern, Infosys Springboard

[contact@linga.engineer](mailto:contact@linga.engineer)

---

**NeuroForge Nexus**  
Software Delivery Coordination Platform