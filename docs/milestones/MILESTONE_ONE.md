# Milestone One: Identity, Access and Employee Management

**Project:** NeuroForge Nexus  
**Milestone:** 01  
**Document Type:** Current Implementation Record  
**Status:** Implemented foundation with outstanding workflows  
**Technology:** Angular 20, Java 25, Spring Boot, PostgreSQL, Keycloak 26.0.7

---

## 1. Milestone Overview

Milestone One establishes the identity, authentication, application authorization and employee-management foundation of NeuroForge Nexus.

The primary objective is to establish a controlled environment in which users can authenticate through a centralized identity provider, while the application independently determines their permissions and employment eligibility.

The milestone introduces:

- Centralized authentication through Keycloak.
- A unified login interface.
- Controlled initial administrator registration.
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

## 4. Controlled Administrator Registration

### Implementation

The application provides a dedicated initial administrator registration route:

`/register-admin`

This is not a public user-registration mechanism.

The initial administrator is established through a controlled bootstrap process.

1. An identity is created in Keycloak by the local identity administrator.
2. Its email must match the configured `INITIAL_ADMIN_EMAIL`.
3. The intended administrator authenticates through Keycloak.
4. The backend validates the signed token and checks the authenticated email against the configured email.
5. The backend locks the singleton initial-registration record in PostgreSQL.
6. The first valid registration creates the application administrator account.
7. The registration state changes from `PENDING` to `COMPLETED`.

The database also checks whether an administrator already exists. Subsequent attempts are rejected.

### Why is the administrator not exposed through public registration?

The administrator role carries authority over employee provisioning and application management.

Allowing anyone to select `ADMIN` during registration would create an unnecessary privilege-escalation risk.

The implementation therefore uses:

- Disabled public Keycloak registration.
- Disabled Direct Access Grants.
- A configured initial administrator email.
- A one-time registration state in PostgreSQL.
- A database lock to protect the initial registration operation.

The administrator is established through a controlled bootstrap process rather than self-assigned through a public form.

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

### Why does the administrator provision employees instead of allowing self-registration?

NeuroForge Nexus models an organizational environment.

An employee's application identity is associated with an organizational role and employment status. These are not simply preferences that an individual should be able to assign to themselves.

Administrator-controlled provisioning provides:

- Controlled account creation.
- Centralized role assignment.
- Prevention of unauthorized application accounts.
- Consistent employee identification.
- A defined entry point for the employment lifecycle.

The application therefore treats employee creation as an administrative operation.

### Important distinction: Identity creation versus credential activation

Employee provisioning creates the Keycloak identity and PostgreSQL application account.

It does not guarantee that the employee has received an activation email or established a password.

The employee must have a valid Keycloak credential before signing in.

For local development, an administrator can establish an initial password through the Keycloak Admin Console.

Email-based activation and password recovery depend on a working Keycloak SMTP configuration.

## 6. Employment Lifecycle Management

### Implementation

Employee employment status is maintained in PostgreSQL.

The implementation defines three employment states:

- `ACTIVE`
- `IN_NOTICE_PERIOD`
- `NOT_EMPLOYED`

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
     NOT_EMPLOYED
```

The backend explicitly validates the permitted transitions.

Invalid or backward transitions are rejected.

### Why introduce a notice period?

An employee's employment lifecycle does not necessarily end immediately when resignation or departure is initiated.

The notice period represents the intermediate state between active employment and completed separation.

It provides a distinct business state that can be recorded and managed instead of treating every departure as an immediate deletion or deactivation.

### Current access behavior

There is an important implementation detail in the current source code.

`AccessService.currentUser()` only resolves accounts whose employment status is `ACTIVE`.

Consequently:

- `ACTIVE`: The account is eligible for protected application access.
- `IN_NOTICE_PERIOD`: The account is retained in PostgreSQL, but protected application API access is denied.
- `NOT_EMPLOYED`: Protected application API access is denied.

Therefore, the current implementation treats entry into the notice period as immediate application-access restriction.

This is an implemented behavior, not an assumption that notice-period employees retain normal access.

Whether notice-period employees should retain limited or full application access is a business policy decision for a future refinement.

### Final employment transition and identity deactivation

When an employee transitions to `NOT_EMPLOYED`:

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

## 10. Implemented Functionality and Outstanding Work

This section distinguishes functionality present in the source code from workflows that still require configuration, integration or further verification.

### Implemented in the current source

- [x] Angular unified login interface.
- [x] Keycloak OIDC integration.
- [x] Authorization Code Flow with PKCE S256 configuration.
- [x] Backend JWT validation.
- [x] PostgreSQL-backed application authorization.
- [x] One-time initial administrator registration.
- [x] Administrator-only employee provisioning endpoint.
- [x] Keycloak employee identity creation through the backend service client.
- [x] Application employee record creation.
- [x] Application-generated employee User IDs.
- [x] Employee listing and profile display.
- [x] Employment status transition validation.
- [x] Notice-period state.
- [x] Final employment transition and deactivation outbox.
- [x] Scheduled Keycloak deactivation worker with retry handling.
- [x] Audit logging for key employee operations.
- [x] Project creation and management foundation.
- [x] Project membership assignment and history.

### Incomplete or requiring further verification

#### 1. Employee activation email

The source creates employee identities but does not establish that an activation email is successfully delivered.

Keycloak email verification is enabled in the realm configuration, but SMTP delivery requires external configuration.

**Remaining work:** Configure SMTP and verify the complete employee activation journey.

#### 2. Forgot password

The Keycloak realm enables the password-reset capability through `resetPasswordAllowed`.

However, enabling the feature in configuration does not prove that the email-based reset workflow is operational.

**Remaining work:** Configure SMTP and test the complete forgot-password process, including the reset link and successful password update.

#### 3. Employee first-time login

An employee identity can be created, but the complete first-time login experience has not been established merely by creating the account.

**Remaining work:** Verify password establishment, email verification where required, first login and application session creation.

#### 4. End-to-end employee provisioning verification

The backend contains the provisioning workflow and the frontend contains the provisioning form.

The complete operation must be verified against a running Keycloak and PostgreSQL environment, including failure handling and cleanup.

#### 5. Notice-period access policy

The current backend denies protected application access to every employee whose status is not `ACTIVE`.

**Remaining work:** Confirm whether `IN_NOTICE_PERIOD` should mean immediate access revocation or restricted access until the final employment transition. Implement the agreed policy consistently across the backend and user experience.

#### 6. Profile management

The current profile view displays authenticated account information.

**Remaining work:** Implement and verify any required profile-editing operations and their authorization rules.

#### 7. Production deployment hardening

The current infrastructure is designed for local development.

**Remaining work:** Configure production secrets, HTTPS, secure hostname settings, SMTP, production database operations, deployment configuration and operational monitoring.

## 11. Milestone One Assessment

Milestone One establishes the foundational identity and access-control model for NeuroForge Nexus.

The most important architectural decision is the separation between:

1. Identity authentication through Keycloak.
2. Application authorization through PostgreSQL.
3. Organizational employee lifecycle management through the application backend.

The implementation also establishes a controlled administrator bootstrap, administrator-driven employee provisioning and a defined employment lifecycle.

The milestone is therefore a functional implementation foundation, but not a fully completed employee onboarding and offboarding experience.

Email-dependent account activation and password recovery, complete first-time employee login verification, and the final notice-period access policy remain important follow-up items.

---

## Author

**Ramalingam Jayavelu**  
Java Virtual Intern, Infosys Springboard

[contact@linga.engineer](mailto:contact@linga.engineer)

---

**NeuroForge Nexus**  
Software Delivery Coordination Platform