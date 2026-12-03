# NeuroForge Nexus

**Software Delivery Coordination Platform**

NeuroForge Nexus is a modular software delivery coordination platform built with Angular 20, Spring Boot, PostgreSQL, and Keycloak. It provides centralized authentication, PostgreSQL-backed application authorization, employee lifecycle management, and project coordination.

## Table of Contents

- [Architecture](#architecture)
- [Prerequisites](#prerequisites)
- [Project Structure](#project-structure)
- [Local Development Setup](#local-development-setup)
- [Authentication and Authorization](#authentication-and-authorization)
- [Initial Administrator Provisioning](#initial-administrator-provisioning)
- [Employee Management](#employee-management)
- [Employment Lifecycle](#employment-lifecycle)
- [Project Coordination](#project-coordination)
- [Database and Persistence](#database-and-persistence)
- [Validation and Testing](#validation-and-testing)
- [Environment and Security](#environment-and-security)
- [Data Persistence and Cleanup](#data-persistence-and-cleanup)
- [Documentation](#documentation)

---

## Architecture

### Technology Stack

| Component | Technology |
|---|---|
| Frontend | Angular 20 |
| Backend | Java 25, Spring Boot |
| Database | PostgreSQL 16 |
| Identity Provider | Keycloak 26.0.7 |
| Authentication | OpenID Connect (OIDC), Authorization Code Flow with PKCE S256 |
| Authorization | PostgreSQL-backed application roles and employment status |
| API | REST |
| Persistence | Spring Data JPA, Hibernate |
| Database Migration | Flyway |
| Backend Build | Maven 3.9.15+ |
| Frontend Build | Node.js 22, npm |
| Local Infrastructure | Docker Compose |
| Application Email | Brevo Transactional Email API |
| Keycloak Email | Custom Brevo EmailSenderProvider |
| Scheduled Termination Processing | Azure Functions |

### System Architecture

```text
                         Browser
                            |
                            v
                    Angular 20 Frontend
                      localhost:4200
                            |
                +-----------+-----------+
                |                       |
                | /auth (proxy)         | REST API
                v                       v
       Keycloak Identity          Spring Boot API
       localhost:8082             localhost:8081
       /auth                           |
                |                      |
                | OIDC / JWT           | JWT validation
                |                      |
                v                      v
        Identity Management       PostgreSQL 16
        Realm: neuroforge-nexus   localhost:5433
                                       |
                              +--------+--------+
                              |                 |
                              v                 v
                       Application Data   Keycloak Data
                       Employee, Roles,   Separate Keycloak
                       Projects, Audit    Schema
```

The browser accesses Keycloak through the Angular development proxy at `http://localhost:4200/auth`. The proxy forwards requests to the Keycloak host port at `http://localhost:8082/auth`.

The Spring Boot backend runs on the host and uses the host-published Keycloak endpoint for JWKS retrieval. Keycloak and PostgreSQL containers communicate over the Docker Compose network.

### Responsibility Separation

| Component | Responsibility |
|---|---|
| Angular | User interface, navigation, and authentication initiation |
| Keycloak | User identities, credentials, OIDC authentication, and token issuance |
| Spring Boot | Business logic, REST APIs, token validation, application authorization, and validation |
| PostgreSQL | Application roles, employment status, employee profiles, projects, assignments, and audit records |
| Brevo | Transactional email delivery for application and Keycloak email workflows |
| Azure Functions | Scheduled invocation of the secured notice-period termination process |

**Authorization principle:** PostgreSQL is authoritative for application roles and employment status. Keycloak role claims and frontend role selections are not authoritative for application API authorization.

Every protected API request is authenticated, and application authorization is evaluated by the backend against application records.

## Prerequisites

Install the following tools before starting local development:

- Docker Desktop using Linux containers
- JDK 25
- Maven 3.9.15 or later
- Node.js 22
- npm

The Azure Function is a separate deployed component. It is not required to run the Angular, Spring Boot, PostgreSQL, and Keycloak local development stack.

## Project Structure

The following is the high-level repository layout:

```text
neuroforge-nexus/
│
├── backend/                 # Spring Boot backend
├── frontend/                # Angular 20 frontend
├── keycloak/                # Realm, bootstrap, theme, and email provider
├── scripts/                 # Local startup and bootstrap scripts
├── docs/                    # Technical and milestone documentation
│   └── milestones/
│       └── milestone-one/
│           ├── README.md
│           ├── ARCHITECTURE.md
│           ├── SYSTEM_DESIGN_DECISIONS.md
│           ├── FUNCTIONAL_WORKFLOWS.md
│           ├── NOTIFICATIONS.md
│           └── VERIFICATION.md
├── .vscode/                 # VS Code configuration
├── .env.example             # Environment variable template
├── .gitignore
├── docker-compose.yml
└── README.md
```

This is a documentation-oriented overview. Refer to the repository for the complete source tree.

## Local Development Setup

### 1. Configure Environment Variables

From the repository root, create a local environment file:

```powershell
Copy-Item .env.example .env
notepad .env
```

Replace example values with local development credentials and secrets.

Important configuration requirements:

- `POSTGRES_PASSWORD` is used by the PostgreSQL container and by the host-run Spring Boot datasource.
- `KC_DB_PASSWORD` must match `POSTGRES_PASSWORD` for the current shared PostgreSQL database topology. Keycloak uses its own database schema.
- `KEYCLOAK_ADMIN_CLIENT_SECRET` must match the confidential backend client's configured secret. The Keycloak bootstrap process configures the client using this value.
- Configure `INITIAL_ADMIN_EMAIL` and `INITIAL_ADMIN_NAME` for the intended initial application administrator.
- Configure `ADMIN_TRANSFER_ENCRYPTION_KEY` with a base64-encoded 32-byte key for administrator-transfer invitation URL encryption.
- Configure Brevo credentials and sender details if email delivery is to be tested.

Do not commit `.env` or place real credentials in documentation, source code, or version control.

### 2. Start Infrastructure

From the repository root, build and start the Docker Compose infrastructure:

```powershell
docker compose up -d --build
```

Check the container status:

```powershell
docker compose ps
```

The local infrastructure includes:

- PostgreSQL 16 with persistent storage.
- Keycloak 26.0.7 using the configured `/auth` relative path.
- The `neuroforge-nexus` realm import configuration.
- The public Angular OIDC client.
- The confidential backend service client.
- The Keycloak-side bootstrap service.
- The custom Keycloak email-sender provider image.

Check the Keycloak OIDC discovery endpoint:

```powershell
curl.exe --fail http://localhost:8082/auth/realms/neuroforge-nexus/.well-known/openid-configuration
```

The expected local Keycloak URLs are:

| Purpose | URL |
|---|---|
| Browser-facing Keycloak base | `http://localhost:4200/auth` |
| Direct host Keycloak base | `http://localhost:8082/auth` |
| Docker-network Keycloak base | `http://keycloak:8080/auth` |
| Realm discovery via host port | `http://localhost:8082/auth/realms/neuroforge-nexus/.well-known/openid-configuration` |

The browser-facing URL is routed through the Angular development proxy. The direct host URL is useful for host-run backend operations and diagnostics. The Docker-network URL is only for containers on the Compose network.

### 3. Start the Backend

Open a separate PowerShell terminal at the repository root:

```powershell
.\scripts\start-backend.ps1
```

Use this script for local startup. It loads the root `.env` into the process environment and runs the initial administrator bootstrap preparation before starting the Spring Boot application. Maven does not load `.env` by itself.

The backend uses the shared `POSTGRES_*` settings for its datasource. Flyway and JPA therefore connect using the same configured database credentials.

The backend listens on:

```text
http://localhost:8081
```

Flyway applies pending application database migrations during backend startup.

### 4. Start the Frontend

Open another PowerShell terminal at the repository root:

```powershell
.\scripts\start-frontend.ps1
```

For a fresh frontend dependency installation, run this once from the `frontend` directory:

```powershell
Set-Location frontend
npm ci
Set-Location ..
```

The Angular application listens on:

```text
http://localhost:4200
```

Open the application in a browser:

`http://localhost:4200`

### 5. Local Service Endpoints

| Component | Endpoint |
|---|---|
| Angular Frontend | `http://localhost:4200` |
| Spring Boot API | `http://localhost:8081` |
| Keycloak direct host endpoint | `http://localhost:8082/auth` |
| Keycloak browser-facing endpoint | `http://localhost:4200/auth` |
| PostgreSQL | `localhost:5433` |
| OIDC discovery | `http://localhost:8082/auth/realms/neuroforge-nexus/.well-known/openid-configuration` |
| Swagger UI | `http://localhost:8081/swagger-ui/index.html` (if enabled by the backend configuration) |
| Backend health | `http://localhost:8081/actuator/health` |

## Authentication and Authorization

### Authentication Flow

The Angular application uses OpenID Connect Authorization Code Flow with PKCE S256.

```text
User
 |
 v
Angular Application
 |
 v
Keycloak Hosted Login
 |
 v
Authorization Code + PKCE
 |
 v
Angular Receives Tokens
 |
 v
Spring Boot API Request
 |
 v
JWT Signature / Issuer / Audience Validation
 |
 v
PostgreSQL Application Authorization
 |
 v
Authorized API Response
```

Angular redirects the user to Keycloak for authentication. Password entry and credential verification take place through Keycloak's hosted authentication interface. The frontend does not send user passwords to Spring Boot.

### Keycloak Clients

| Client | Type | Responsibility |
|---|---|---|
| `neuroforge-client` | Public | Angular browser authentication |
| `neuroforge-backend` | Confidential | Backend-to-Keycloak identity management |

The frontend client uses Authorization Code Flow with PKCE S256. Implicit Flow and Direct Access Grants must remain disabled.

The confidential backend client uses service-account authentication for permitted Keycloak administration operations. Its client secret must remain server-side.

### Token Validation

The backend validates access tokens, including:

- JWT signature.
- Expected issuer.
- Token time claims, including expiration.
- Required identity claims.
- Expected API audience: `neuroforge-api`.

The `azp` claim is not a replacement for validating the `aud` claim.

The local configuration expects the issuer:

```text
http://localhost:4200/auth/realms/neuroforge-nexus
```

and the host-reachable JWKS endpoint:

```text
http://localhost:8082/auth/realms/neuroforge-nexus/protocol/openid-connect/certs
```

The actual discovery document and issued token claims should be checked against a running local environment when validating configuration changes.

### Application Authorization

- Keycloak authenticates user identities and manages credentials.
- Spring Boot validates access tokens.
- PostgreSQL provides the authoritative application role and employment status.
- Application permissions are evaluated by the backend for protected operations.
- Keycloak role claims are not authoritative for application authorization.
- A role selected in the login interface is only a requested role and cannot grant privileges.
- Employees can authenticate using their registered email or Employee ID, according to the application's login behavior.
- Existing Employee IDs are preserved through role changes.

For example, selecting `ADMIN` in the login interface does not grant administrator access to an employee whose PostgreSQL application role is `DEVELOPER`.

## Initial Administrator Provisioning

The first application administrator is provisioned through a controlled bootstrap workflow. It is not public self-registration.

The Spring Boot initial administrator bootstrap is distinct from the Keycloak master-realm infrastructure administrator and from the separate Keycloak container bootstrap service.

### Configuration

Configure:

- `INITIAL_ADMIN_EMAIL`: email address of the intended initial application administrator.
- `INITIAL_ADMIN_NAME`: display name for a newly created identity.
- `INITIAL_ADMIN_EXISTING_KEYCLOAK_SUBJECT`: optional exact Keycloak subject to adopt an explicitly approved existing identity.

### Bootstrap Workflow

The initial administrator workflow:

1. Reads the configured initial administrator details.
2. Checks the application registration state to avoid creating duplicate initial administrators.
3. If an existing Keycloak identity is to be adopted, validates the explicitly configured subject and the identity's expected email and enabled state.
4. Otherwise, creates a new Keycloak identity and configures a Keycloak-hosted `UPDATE_PASSWORD` action.
5. Creates or completes the application administrator record with the `ADMIN` role and `ACTIVE` employment status.
6. Records the bootstrap state and relevant audit information.

For a newly created identity, the administrator completes password setup through Keycloak. When an explicitly approved existing identity is adopted, its existing password is not reset by the adoption workflow.

The bootstrap is designed to be idempotent. Do not manually repeat or reset completed bootstrap state without understanding the registration record and current application administrator.

The local startup script `scripts/start-backend.ps1` invokes the initial administrator bootstrap preparation before starting the backend. The separate Compose service `keycloak-bootstrap` configures Keycloak-side clients and related identity-provider settings; it does not replace the application administrator bootstrap.

The Keycloak master-realm bootstrap administrator configured through `KEYCLOAK_ADMIN` is an infrastructure operator account. It is separate from the NeuroForge application administrator.

### Administrator Transfer

After initial setup, administrator access changes use the separate **Transfer Admin Access** workflow.

- The current administrator initiates a transfer invitation for the intended recipient's email address.
- The recipient may be a new person who does not yet have an employee account.
- The recipient must complete the protected `/register-admin?transferToken=...` invitation-acceptance workflow.
- The invitation is validated before administrator access is transferred.
- The current administrator remains active while the transfer is pending.
- On successful transfer, the recipient receives the application administrator role and the previous administrator is moved to the `DEVELOPER` role according to the implemented transfer transaction.
- The current administrator cannot terminate themselves while they still hold administrator responsibility.

Set `ADMIN_TRANSFER_ENCRYPTION_KEY` in `.env` to a unique base64-encoded 32-byte key. Generate a value in PowerShell with:

```powershell
$bytes = New-Object byte[] 32
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
[Convert]::ToBase64String($bytes)
$rng.Dispose()
```

Keep the key stable across application restarts and while invitation emails are pending retries. It is used to encrypt bearer invitation URLs stored in the email outbox.

### Security Restrictions

- Public Keycloak user registration must remain disabled.
- Direct Access Grants must remain disabled.
- Initial administrator bootstrap is not a general-purpose registration mechanism.
- `/register-admin` must only accept a valid administrator-transfer invitation.
- Do not expose Keycloak confidential client secrets to the frontend.
- Do not send user passwords through Spring Boot.

## Employee Management

Administrators provision employees through the Employee Management module.

### Employee Provisioning

The provisioning workflow:

1. Accepts employee profile information.
2. Requires the administrator to verify email ownership before provisioning.
3. Creates the corresponding Keycloak identity through the confidential backend service client.
4. Creates the application employee record in PostgreSQL.
5. Assigns the selected application role.
6. Maintains the employee's employment status.

The application generates a unique Employee ID for each employee.

Employee IDs remain stable when roles change. The role prefix in an existing ID is not an authorization claim. Ordinary employee provisioning and role changes cannot grant `ADMIN`; administrator access uses the separate transfer workflow.

### Employee Credentials

Employee credentials are managed by Keycloak.

- An administrator provisions the employee account.
- A Keycloak-hosted password setup email is sent only after an administrator explicitly selects **Send Password Setup**.
- The employee sets their password through Keycloak.
- The application never receives the employee's password.
- **Resend Setup Link** reissues the setup action; it does not independently change an existing password.
- Employee provisioning does not require Keycloak `VERIFY_EMAIL`, because the administrator verifies email ownership before provisioning.
- A forced first-login password change is not required by the current employee provisioning policy.
- Forgot-password is a separate Keycloak password-reset workflow.

The Keycloak Brevo EmailSenderProvider handles Keycloak-generated password setup and recovery messages. Employee lifecycle notifications and administrator-transfer invitations use the Spring application email service and Brevo Transactional Email API. These are separate delivery paths; SMTP is not used.

For an existing Keycloak realm, the Keycloak bootstrap process can be run to reconcile the configured required-action and password-policy settings:

```powershell
docker compose run --rm keycloak-bootstrap
```

Do not delete the PostgreSQL volume to apply realm configuration changes.

## Employment Lifecycle

Supported employment transitions:

```text
ACTIVE
   |
   v
IN_NOTICE_PERIOD
   |
   v
TERMINATED
```

Key lifecycle rules:

- Employment status is maintained in PostgreSQL.
- Employee records and audit history are retained.
- Employees submit resignation requests.
- An administrator can approve or deny a resignation request.
- Approval starts the notice-period process.
- Denial requires an internal rejection reason, leaves the employee `ACTIVE`, and starts a three-month cooldown.
- The internal rejection reason is not included in employee-facing email.
- Administrator accounts remain `ACTIVE` while they hold administrator responsibility. Administrator access must be transferred before the former administrator can leave that role.
- The expected last day uses configurable `NOTICE_PERIOD_DAYS` calendar days in `Asia/Kolkata`, defaulting to 90 days.
- A scheduled Azure Function is configured to invoke the secured backend termination process daily at midnight IST.
- The Function App uses its configured Keycloak client credentials and the secured termination API endpoint.
- Termination queues Keycloak account deactivation and revokes existing sessions.
- Lifecycle email delivery is asynchronous and retryable.
- Employee records are not deleted when employment ends.

The Azure Function is a separately deployed component. Its schedule and environment settings must be configured in the Azure Function App. The existence of the configuration does not, by itself, establish that a deployed timer has executed successfully.

Relevant Function App settings include:

- `KEYCLOAK_BASE_URL`
- `KEYCLOAK_REALM`
- `KEYCLOAK_CLIENT_ID` (configured for the notice scheduler client)
- `KEYCLOAK_CLIENT_SECRET`
- `NOTICE_TERMINATION_API_URL`
- `NOTICE_TERMINATION_CRON`

The Function App also requires its Azure Functions runtime and storage configuration. Keep production credentials in Azure Key Vault or an equivalent secret store, and ensure the Function App can reach Keycloak and the backend over the required network paths.

## Project Coordination

The project coordination module supports project and membership management.

- Administrators and authorized project managers can create and manage projects according to their permissions.
- Project managers can manage projects they own.
- Employees can be assigned to projects.
- Project membership maintains its own active and ended history.
- Project assignments do not change an employee's employment status.
- Access to project resources is checked by the backend.

## Database and Persistence

PostgreSQL stores application data and Keycloak identity-provider data in separate schemas within the configured database.

Application data includes:

- Employee records and profiles.
- Application roles.
- Employment status.
- Resignation requests and lifecycle records.
- Project information.
- Project assignments.
- Audit records.
- Initial administrator registration state.
- Email outbox and related delivery state.

Keycloak stores its identity-provider data in its own schema.

Flyway manages application database migrations. Spring Data JPA and Hibernate provide application persistence operations.

The PostgreSQL Docker volume preserves local data when containers are stopped or recreated without deleting the volume.

## Validation and Testing

Run these commands from the repository root unless otherwise specified.

### Backend Tests

```powershell
mvn -f backend\pom.xml test
```

### Frontend Tests

```powershell
Set-Location frontend
npm ci
npm test -- --watch=false
```

### Frontend Production Build

From the `frontend` directory:

```powershell
npm run build
```

### Docker Compose Configuration Validation

From the repository root:

```powershell
docker compose config --quiet
```

### Backend Health Check

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
```

### Keycloak Discovery Check

```powershell
curl.exe --fail http://localhost:8082/auth/realms/neuroforge-nexus/.well-known/openid-configuration
```

A successful configuration check or build does not replace end-to-end verification of authentication, authorization, email delivery, or scheduled Azure processing. Record observed runtime results in the milestone verification documentation.

## Environment and Security

- Use environment variables for secrets and deployment-specific configuration.
- Never commit `.env` files containing real credentials.
- Keep the Keycloak backend client confidential.
- Do not enable unrestricted Keycloak service-account permissions.
- Keep public registration and Direct Access Grants disabled.
- Validate JWT signatures, issuer, expiration, and audience on the backend.
- Evaluate application roles and employment status from PostgreSQL.
- Do not trust frontend role selections for authorization.
- Use HTTPS and secure hostname configuration in production.
- Configure persistent storage and backups for PostgreSQL.
- Configure Brevo API credentials and verified sender identities before relying on email delivery.
- Store production secrets in Azure Key Vault or an equivalent secret store.
- Replace all development credentials and local URLs before deployment.

## Data Persistence and Cleanup

Stop local containers without deleting persisted data:

```powershell
docker compose down
```

This stops and removes the Compose containers and network while preserving the PostgreSQL volume.

**Warning:** The following command removes the Compose volumes, including persisted application and Keycloak database data:

```powershell
docker compose down -v
```

Do not use this command unless a complete local environment reset is explicitly intended.

## Documentation

Technical and milestone documentation is maintained under `docs/`.

| Document | Description |
|---|---|
| `docs/DEVELOPMENT_ENVIRONMENT.md` | Local development environment, infrastructure, and startup |
| `docs/KEYCLOAK_CONFIGURATION.md` | Keycloak realm, clients, authentication, and integration configuration |
| `docs/milestones/milestone-one/README.md` | Milestone-one overview |
| `docs/milestones/milestone-one/ARCHITECTURE.md` | Milestone-one architecture |
| `docs/milestones/milestone-one/SYSTEM_DESIGN_DECISIONS.md` | Recorded system design decisions |
| `docs/milestones/milestone-one/FUNCTIONAL_WORKFLOWS.md` | Functional workflows and business rules |
| `docs/milestones/milestone-one/NOTIFICATIONS.md` | Notification and email workflows |
| `docs/milestones/milestone-one/VERIFICATION.md` | Runtime verification results and untested items |

---

## Author

**Ramalingam Jayavelu**  
Java Virtual Intern, Infosys Springboard

[contact@linga.engineer](mailto:contact@linga.engineer)

---

**NeuroForge Nexus**  
*Software Delivery Coordination Platform*
