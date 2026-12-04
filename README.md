# NeuroForge Nexus

**Software Delivery Coordination Platform**

NeuroForge Nexus is a software delivery coordination platform built around employee management, project coordination, sprint planning, and task tracking.

The application uses Angular 20 for the frontend, Spring Boot with Java 25 for the backend, PostgreSQL for application data, and Keycloak for identity management.

The design separates identity from application authorization. Keycloak handles user authentication and credentials, while the backend uses PostgreSQL to determine application roles, employment status, and access permissions.

The project is developed incrementally through milestones. Milestone 1 established the authentication, employee, employment lifecycle, and project management foundation. Milestone 2 added sprint and task management, Kanban workflows, progress tracking, and asynchronous task events through Apache Kafka.

---

## Table of Contents

- [Architecture](#architecture)
- [Technology Stack](#technology-stack)
- [Repository Structure](#repository-structure)
- [Local Development Setup](#local-development-setup)
- [Authentication and Authorization](#authentication-and-authorization)
- [Administrator Provisioning and Transfer](#administrator-provisioning-and-transfer)
- [Employee Management](#employee-management)
- [Employment Lifecycle](#employment-lifecycle)
- [Project and Sprint Management](#project-and-sprint-management)
- [Task Management and Kanban](#task-management-and-kanban)
- [Kafka Event Processing](#kafka-event-processing)
- [Database and Persistence](#database-and-persistence)
- [Testing and Validation](#testing-and-validation)
- [Security Considerations](#security-considerations)
- [Stopping and Resetting the Environment](#stopping-and-resetting-the-environment)
- [Technical Documentation](#technical-documentation)

---

## Architecture

### Technology Stack

| Component | Technology |
|---|---|
| Frontend | Angular 20 |
| Backend | Java 25, Spring Boot |
| Database | PostgreSQL 16 |
| Identity Provider | Keycloak 26.0.7 |
| Authentication | OpenID Connect, Authorization Code Flow with PKCE S256 |
| Application Authorization | PostgreSQL-backed roles and employment status |
| API | REST |
| Persistence | Spring Data JPA, Hibernate |
| Database Migrations | Flyway |
| Event Broker | Apache Kafka 3.9.0 |
| Backend Build | Maven 3.9.15+ |
| Frontend Build | Node.js 22, npm |
| Local Infrastructure | Docker Compose |
| Application Email | Brevo Transactional Email API |
| Keycloak Email | Custom Brevo EmailSenderProvider |
| Scheduled Termination Processing | Azure Functions |

### System Overview

```text
                         Browser
                            |
                            v
                    Angular 20 Frontend
                     localhost:4200
                            |
                 +----------+----------+
                 |                     |
                 | /auth               | REST API
                 |                     |
                 v                     v
             Keycloak             Spring Boot
          localhost:8082         localhost:8081
                 |                     |
                 | OIDC / JWT          | JWT validation
                 |                     |
                 v                     v
          Identity Management      Application Logic
                                        |
                          +-------------+-------------+
                          |             |             |
                          v             v             v
                      PostgreSQL      Kafka       Brevo API
                      localhost:5433  :9092       Email
                          |
                 +--------+---------+
                 |                  |
                 v                  v
           Application Data    Keycloak Data
           neuroforge schema   Separate schema
```

The browser accesses Keycloak through the Angular development proxy at `/auth`. The proxy forwards requests to Keycloak on port `8082`.

The Spring Boot application runs on the host during local development. It uses the host-published Keycloak endpoint for token-related operations and connects to PostgreSQL through port `5433`.

The Kafka broker runs as a separate Docker Compose service. The backend publishes task events to it through the transactional outbox workflow.

### Component Responsibilities

| Component | Responsibility |
|---|---|
| Angular | Application interface, navigation, and authentication initiation |
| Keycloak | User identities, credentials, authentication, and token issuance |
| Spring Boot | Business rules, REST APIs, token validation, and application authorization |
| PostgreSQL | Employee records, roles, employment status, projects, sprints, tasks, and audit data |
| Kafka | Asynchronous delivery of task-related events |
| Brevo | Transactional email delivery |
| Azure Functions | Scheduled invocation of the secured employment termination process |

**Authorization rule:** Keycloak establishes who the user is. PostgreSQL determines what that user is allowed to do within NeuroForge Nexus.

A role displayed or selected in the frontend is never sufficient to grant application privileges. The backend makes authorization decisions using application records.

---

## Technology Stack

The project uses separate tools for separate responsibilities rather than relying on one framework to handle the entire application.

- Angular manages the browser interface and frontend navigation.
- Spring Boot implements business workflows and exposes REST endpoints.
- PostgreSQL stores the application's persistent state.
- Flyway controls database schema changes.
- Keycloak handles authentication and identity management.
- Kafka carries task events between backend processing components.
- Docker Compose provides the local infrastructure.

The backend owns the business rules. The frontend presents and interacts with those rules, but it is not the authority for enforcing them.

---

## Repository Structure

```text
neuroforge-nexus/
│
├── backend/                  # Spring Boot application
├── frontend/                 # Angular application
├── keycloak/                 # Realm configuration, bootstrap and theme
├── scripts/                  # Local startup and bootstrap scripts
├── docs/
│   └── milestones/
│       ├── milestone-one/
│       └── milestone-two/
│
├── .vscode/                  # VS Code configuration
├── .env.example              # Environment variable template
├── .gitignore
├── docker-compose.yml
└── README.md
```

The README provides the entry point. Detailed architecture decisions, workflows, API contracts, and verification records are maintained under `docs/`.

---

## Local Development Setup

### Prerequisites

Install the following tools:

- Docker Desktop with Linux containers
- JDK 25
- Maven 3.9.15 or later
- Node.js 22
- npm

The Azure Function is a separately deployed component. It is not required to run the local application stack.

### 1. Configure Environment Variables

Open PowerShell at the repository root:

```powershell
Copy-Item .env.example .env
notepad .env
```

Replace the example values with your local development credentials.

Important settings:

| Variable | Purpose |
|---|---|
| `POSTGRES_PASSWORD` | PostgreSQL password used by the container and backend |
| `KC_DB_PASSWORD` | Keycloak database password; must match `POSTGRES_PASSWORD` in the current topology |
| `KEYCLOAK_ADMIN_PASSWORD` | Local Keycloak infrastructure administrator password |
| `KEYCLOAK_ADMIN_CLIENT_SECRET` | Confidential backend client's secret |
| `INITIAL_ADMIN_EMAIL` | Email of the initial application administrator |
| `INITIAL_ADMIN_NAME` | Display name of the initial administrator |
| `ADMIN_TRANSFER_ENCRYPTION_KEY` | Base64-encoded 32-byte key used for administrator-transfer invitation encryption |
| `BREVO_API_KEY` | Brevo API key, if email delivery is being tested |

For Milestone 2, the following variables configure Kafka:

| Variable | Purpose |
|---|---|
| `KAFKA_PORT` | Host port exposed by the Kafka broker |
| `KAFKA_BOOTSTRAP_SERVERS` | Broker address used by the backend |
| `KAFKA_TASK_EVENTS_ENABLED` | Enables or disables task-event publishing |
| `KAFKA_TASK_EVENTS_TOPIC` | Task-event topic name |

Do not commit `.env` or place actual credentials in source code or documentation.

### 2. Start Docker Infrastructure

From the repository root:

```powershell
docker compose up -d --build
```

Check the running services:

```powershell
docker compose ps
```

The local infrastructure includes:

- PostgreSQL 16 with persistent storage.
- Keycloak 26.0.7 using the `/auth` relative path.
- Keycloak realm and client configuration.
- The Keycloak bootstrap service.
- The custom Keycloak email provider.
- Apache Kafka for Milestone 2 task events.

Check the Keycloak discovery endpoint:

```powershell
curl.exe --fail http://localhost:8082/auth/realms/neuroforge-nexus/.well-known/openid-configuration
```

Expected local service addresses:

| Purpose | Address |
|---|---|
| Angular application | `http://localhost:4200` |
| Spring Boot API | `http://localhost:8081` |
| Keycloak through Angular proxy | `http://localhost:4200/auth` |
| Keycloak direct host endpoint | `http://localhost:8082/auth` |
| Keycloak from Compose network | `http://keycloak:8080/auth` |
| PostgreSQL | `localhost:5433` |
| Kafka | `localhost:9092` |

### 3. Start the Backend

Open a separate PowerShell terminal at the repository root:

```powershell
.\scripts\start-backend.ps1
```

The startup script loads the root `.env` into the process environment and performs the initial administrator bootstrap preparation before starting Spring Boot.

Maven does not automatically load `.env`. Use the supplied script for the intended local startup workflow.

The backend listens on:

```text
http://localhost:8081
```

Flyway applies pending application database migrations during startup. Hibernate validates the database schema against the application's entity mappings.

### 4. Start the Frontend

Open another PowerShell terminal:

```powershell
.\scripts\start-frontend.ps1
```

For a fresh dependency installation, run:

```powershell
Set-Location frontend
npm ci
Set-Location ..
```

Open:

```text
http://localhost:4200
```

### 5. Useful Local Endpoints

| Service | Endpoint |
|---|---|
| Angular | `http://localhost:4200` |
| Backend API | `http://localhost:8081` |
| Swagger UI | `http://localhost:8081/swagger-ui/index.html` |
| Backend health | `http://localhost:8081/actuator/health` |
| Keycloak discovery | `http://localhost:8082/auth/realms/neuroforge-nexus/.well-known/openid-configuration` |

Swagger UI is available when enabled by the backend configuration.

---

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
JWT Signature, Issuer and Audience Validation
  |
  v
PostgreSQL Application Authorization
  |
  v
Authorized API Response
```

The user enters credentials on Keycloak's hosted login page. Angular redirects the browser to Keycloak and receives the authentication result through the OIDC flow.

The frontend does not send user passwords to the Spring Boot backend.

### Keycloak Clients

| Client | Type | Responsibility |
|---|---|---|
| `neuroforge-client` | Public | Angular browser authentication |
| `neuroforge-backend` | Confidential | Backend-to-Keycloak identity management |

The public client uses Authorization Code Flow with PKCE S256.

Implicit Flow and Direct Access Grants must remain disabled.

The confidential backend client uses service-account authentication for permitted identity-management operations. Its secret must remain on the server side.

### JWT Validation

The backend validates access tokens before processing protected API requests.

Validation includes:

- JWT signature.
- Expected issuer.
- Token expiration and relevant time claims.
- Required identity claims.
- Expected API audience: `neuroforge-api`.

The `azp` claim does not replace audience validation.

The local issuer is:

```text
http://localhost:4200/auth/realms/neuroforge-nexus
```

The host-reachable JWKS endpoint is:

```text
http://localhost:8082/auth/realms/neuroforge-nexus/protocol/openid-connect/certs
```

The issuer in the token must match the configured issuer. When changing Keycloak URL settings, check the actual discovery document and issued token claims rather than relying only on the configuration file.

### Application Authorization

Authentication and authorization are deliberately separate.

- Keycloak authenticates identities.
- Spring Boot validates access tokens.
- PostgreSQL stores application roles and employment status.
- Backend services evaluate permissions for protected operations.
- Frontend role selections do not grant privileges.

For example, selecting `ADMIN` on a login interface does not make a developer an administrator. The backend checks the user's actual application role in PostgreSQL.

Employee IDs also remain stable across role changes. An Employee ID prefix is not an authorization mechanism.

---

## Administrator Provisioning and Transfer

### Initial Administrator

The initial application administrator is established through a controlled bootstrap process, not public self-registration.

This administrator is different from:

- The Keycloak master-realm infrastructure administrator.
- The Keycloak container bootstrap service account.
- Ordinary employee accounts.

Configure the following variables:

```dotenv
INITIAL_ADMIN_EMAIL=admin@example.com
INITIAL_ADMIN_NAME=Initial Administrator
INITIAL_ADMIN_EXISTING_KEYCLOAK_SUBJECT=
```

The bootstrap process:

1. Reads the configured administrator details.
2. Checks the application registration state to prevent duplicate initial administrators.
3. If an existing Keycloak identity is explicitly selected for adoption, validates its subject, email, and enabled state.
4. Otherwise, creates the Keycloak identity and configures the hosted password setup action.
5. Creates or completes the application administrator record with the `ADMIN` role and `ACTIVE` employment status.
6. Records the bootstrap state and relevant audit information.

For a newly created identity, the administrator completes password setup through Keycloak. Adopting an existing identity does not automatically reset its password.

The bootstrap is designed to be idempotent. Do not manually repeat or reset completed bootstrap state without checking the existing registration record and administrator account.

The `scripts/start-backend.ps1` script prepares the initial application administrator. The separate Compose `keycloak-bootstrap` service configures Keycloak-side clients and identity-provider settings. They perform different jobs.

### Administrator Transfer

After initial setup, administrator access is transferred through the dedicated **Transfer Admin Access** workflow.

The process is separate from ordinary employee provisioning.

- The current administrator initiates an invitation using the recipient's email address.
- The recipient does not need to have an existing employee account.
- The recipient must complete the protected `/register-admin?transferToken=...` invitation workflow.
- The invitation is validated before administrator access changes.
- The current administrator remains active while the invitation is pending.
- Once the transfer succeeds, the recipient receives the `ADMIN` role and the previous administrator moves to the `DEVELOPER` role.
- The administrator cannot terminate themselves while they still hold administrator responsibility.

The encryption key must be a unique base64-encoded value representing exactly 32 bytes.

Generate a local key using PowerShell:

```powershell
$bytes = New-Object byte[] 32
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
[Convert]::ToBase64String($bytes)
$rng.Dispose()
```

Keep the key stable while encrypted invitations may still need to be processed. It is used to encrypt invitation URLs stored in the email outbox.

### Security Restrictions

- Public Keycloak registration must remain disabled.
- Direct Access Grants must remain disabled.
- Initial administrator bootstrap must not become a general registration mechanism.
- `/register-admin` must only accept valid administrator-transfer invitations.
- Confidential client secrets must never reach the frontend.
- User passwords must not be sent through Spring Boot.

---

## Employee Management

Employee accounts are provisioned by administrators through the Employee Management module.

The provisioning workflow:

1. The administrator enters the employee's profile information.
2. The administrator verifies ownership of the email address before provisioning.
3. The backend creates the corresponding Keycloak identity through its confidential service client.
4. The application creates the employee record in PostgreSQL.
5. The selected application role is assigned.
6. Employment status is maintained by the application.

Each employee receives a unique Employee ID.

Employee IDs remain unchanged when application roles change. Ordinary provisioning and role changes cannot grant `ADMIN`; administrator access is handled through the separate transfer workflow.

### Employee Credentials

Keycloak manages employee credentials.

- The administrator provisions the account.
- A password setup email is sent only when the administrator explicitly selects **Send Password Setup**.
- The employee sets their password through Keycloak.
- The application never receives the employee's password.
- **Resend Setup Link** reissues the setup action; it does not independently change an existing password.
- Keycloak `VERIFY_EMAIL` is not required for provisioned employees because the administrator verifies email ownership before provisioning.
- A forced first-login password change is not part of the current employee provisioning policy.
- Forgot-password is handled through Keycloak's separate password-reset workflow.

There are two email delivery paths:

| Email type | Delivery path |
|---|---|
| Keycloak password setup and recovery | Custom Keycloak Brevo EmailSenderProvider |
| Application notifications and administrator-transfer invitations | Spring Boot email service and Brevo Transactional Email API |

These paths are separate. SMTP is not used.

To rerun the Keycloak bootstrap service when reconciling configuration in an existing realm:

```powershell
docker compose run --rm keycloak-bootstrap
```

Do not delete the PostgreSQL volume simply to apply realm configuration changes.

---

## Employment Lifecycle

Employment status is stored in PostgreSQL and follows this lifecycle:

```text
ACTIVE
  |
  v
IN_NOTICE_PERIOD
  |
  v
TERMINATED
```

### Resignation Workflow

Employees submit resignation requests. An administrator can approve or deny them.

**Approval:**

- Starts the notice-period process.
- Moves the employee into `IN_NOTICE_PERIOD`.
- Establishes the expected last working day.

**Denial:**

- Requires a mandatory internal rejection reason.
- Keeps the employee `ACTIVE`.
- Starts a three-month cooldown before another resignation request.
- Keeps the internal rejection reason out of employee-facing email.

Administrator accounts must remain `ACTIVE` while they hold administrator responsibility. Administrator access must be transferred before the former administrator can leave that role.

### Notice Period and Termination

The notice period is configurable through:

```dotenv
NOTICE_PERIOD_DAYS=90
```

The expected last day is calculated using calendar days in the `Asia/Kolkata` time zone.

A separately deployed Azure Function is configured to invoke the secured backend termination process daily at midnight IST.

The termination workflow:

- Checks eligible employees whose notice period has ended.
- Queues Keycloak account deactivation.
- Revokes existing Keycloak sessions.
- Retains employee records and audit history.
- Uses asynchronous, retryable email delivery for lifecycle notifications.

The Azure Function is not part of the local Docker Compose application stack. Its schedule and runtime configuration must be maintained in the deployed Function App.

Relevant settings include:

- `KEYCLOAK_BASE_URL`
- `KEYCLOAK_REALM`
- `KEYCLOAK_CLIENT_ID`
- `KEYCLOAK_CLIENT_SECRET`
- `NOTICE_TERMINATION_API_URL`
- `NOTICE_TERMINATION_CRON`

The Function App also requires its Azure Functions runtime and storage configuration. Production secrets should be stored in Azure Key Vault or an equivalent secret-management service.

A configured schedule does not, by itself, prove that a deployed function has executed successfully.

---

## Project and Sprint Management

The project coordination module maintains projects, project ownership, and team membership.

Project-related rules include:

- Administrators and authorized project managers can create and manage projects according to their permissions.
- Project managers can manage projects they own.
- Employees can be assigned to projects.
- Project membership maintains its own active and ended history.
- Project assignment does not change employment status.
- Backend authorization checks apply to project operations.

Milestone 2 extends project coordination with sprint planning.

### Sprint Management

A sprint belongs to an existing project.

Authorized users can:

- Create sprints with a name, goal, and date range.
- View sprints belonging to a project.
- View active and completed sprints.
- Open individual sprint details.
- Update permitted sprint information.
- Complete a sprint.

Sprint data is stored in PostgreSQL. Sprint completion and task progress are handled through backend business rules rather than frontend-only state.

---

## Task Management and Kanban

Tasks are created within a sprint and assigned to eligible project-team members.

Each task supports:

- Title and description.
- Assignee.
- Priority: `LOW`, `MEDIUM`, `HIGH`, or `CRITICAL`.
- Story-point estimate from 1 to 100.
- Current status.
- Status transition history.

The Kanban board presents three columns:

```text
+-------------+-------------+-------------+
|    TO DO    | IN PROGRESS |    DONE     |
+-------------+-------------+-------------+
|             |             |             |
|    Tasks    |    Tasks    |    Tasks    |
|             |             |             |
+-------------+-------------+-------------+
```

Users can move tasks between columns using drag-and-drop or the accessible status-selection controls.

Status changes are persisted through the backend API. The application records task status history, which is also used by sprint progress reporting.

### My Tasks

The My Tasks view lists tasks assigned to the authenticated employee.

The backend identifies the current user from the authenticated request. It does not rely on a client-supplied user ID to decide whose tasks should be displayed.

### Sprint Dashboard

The sprint dashboard provides information about:

- Total tasks.
- Tasks by status.
- Story-point totals.
- Completed story points.
- Completion percentage.
- Sprint velocity.
- Completed sprint count.
- Burndown based on task status history.

The dashboard derives its metrics from persisted sprint and task data. It does not treat a frontend counter as the source of truth.

---

## Kafka Event Processing

Milestone 2 introduces Apache Kafka for asynchronous task-event delivery.

The application uses a transactional outbox pattern rather than publishing directly to Kafka as part of the task request.

### Why an Outbox?

A task update and its corresponding event must not become inconsistent.

For example, if the database successfully saves a task but Kafka is temporarily unavailable, the event still needs to be delivered later.

The outbox approach addresses this by recording the event in PostgreSQL within the same database transaction as the task mutation.

### Event Flow

```text
Task API Request
       |
       v
Task Service
       |
       v
Database Transaction
       |
       +--------------------+
       |                    |
       v                    v
   Update Task         Insert Outbox Event
       |                    |
       +----------+---------+
                  |
                  v
             Transaction
               Commits
                  |
                  v
          Outbox Worker
                  |
                  v
             Kafka Broker
                  |
                  v
       neuroforge.task.events
```

The outbox worker periodically checks for pending events, claims them for processing, and publishes them to Kafka.

The event types include:

- `TaskCreated`
- `TaskUpdated`
- `TaskCompleted`

The worker maintains delivery state and handles retry and failure conditions using the configured attempt limits and cooldown periods.

### Local Kafka Configuration

The local Compose setup uses Apache Kafka 3.9.0 in KRaft mode.

The default broker address is:

```text
localhost:9092
```

The task-event topic is:

```text
neuroforge.task.events
```

Kafka is used for asynchronous event delivery. It does not replace the REST API or PostgreSQL as the source of truth for task state.

The frontend reads application state through backend APIs. Kafka is the event transport behind the backend, not a direct browser-to-broker synchronization mechanism.

---

## Database and Persistence

PostgreSQL stores the application data and Keycloak identity-provider data in separate schemas within the configured database.

The application schema contains records such as:

- Employee profiles and application roles.
- Employment status and resignation requests.
- Lifecycle and audit records.
- Project information and project memberships.
- Sprint and task records.
- Task status history.
- Kafka outbox events.
- Email outbox records.
- Initial administrator registration state.

Keycloak maintains its own identity-provider data in a separate schema.

### Database Migrations

Flyway manages application schema changes.

The migration history is incremental:

- Earlier migrations establish the Milestone 1 application foundation.
- `V8__milestone2_sprint_task_kafka.sql` adds the Milestone 2 sprint, task, status-history, and Kafka outbox tables.

Hibernate is configured to validate the schema rather than automatically modify it.

The PostgreSQL Docker volume preserves data when containers are stopped or recreated without removing the volume.

---

## Testing and Validation

Run commands from the repository root unless stated otherwise.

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

### Docker Compose Validation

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

A successful build or automated test run is not the same as a successful live integration test.

Authentication, authorization, database migrations, email delivery, Kafka publishing, and scheduled Azure processing should be verified in their respective runtime environments. Observed results and outstanding checks belong in the milestone verification documents.

---

## Security Considerations

The following rules are part of the application's design:

- Keep `.env` and real credentials out of version control.
- Keep confidential Keycloak client secrets on the backend.
- Do not enable public Keycloak registration or Direct Access Grants.
- Use Authorization Code Flow with PKCE S256 for browser authentication.
- Validate JWT signature, issuer, expiration, and audience.
- Use PostgreSQL as the authority for application roles and employment status.
- Do not trust frontend role selections for authorization.
- Apply backend authorization checks to protected resources and operations.
- Keep administrator provisioning separate from ordinary employee provisioning.
- Preserve administrator-transfer validation.
- Use HTTPS and appropriate hostname configuration in production.
- Configure persistent database storage and backups.
- Store production secrets in Azure Key Vault or an equivalent secret store.
- Configure Brevo credentials and verified sender identities before relying on email delivery.

---

## Stopping and Resetting the Environment

To stop the local services without deleting persistent data:

```powershell
docker compose down
```

This removes the Compose containers and network but preserves the PostgreSQL volume.

To remove the Compose volumes as well:

```powershell
docker compose down -v
```

**Warning:** This removes persisted PostgreSQL data, including application and Keycloak data.

Use the second command only when a complete local environment reset is intended.

---

## Technical Documentation

Detailed implementation and design documentation is maintained under `docs/`.

| Document | Purpose |
|---|---|
| `docs/DEVELOPMENT_ENVIRONMENT.md` | Local environment and startup instructions |
| `docs/KEYCLOAK_CONFIGURATION.md` | Keycloak realm, clients, and integration |
| `docs/milestones/milestone-one/README.md` | Milestone 1 overview |
| `docs/milestones/milestone-one/ARCHITECTURE.md` | Milestone 1 architecture |
| `docs/milestones/milestone-one/SYSTEM_DESIGN_DECISIONS.md` | Recorded design decisions |
| `docs/milestones/milestone-one/FUNCTIONAL_WORKFLOWS.md` | Functional workflows and business rules |
| `docs/milestones/milestone-one/NOTIFICATIONS.md` | Email and notification workflows |
| `docs/milestones/milestone-one/VERIFICATION.md` | Runtime verification records |
| `docs/milestones/milestone-two/README.md` | Milestone 2 overview |
| `docs/milestones/milestone-two/ARCHITECTURE.md` | Sprint, task, permissions, and Kafka architecture |
| `docs/milestones/milestone-two/API_AND_DATABASE.md` | API contracts and database schema |

---

## Author

**Ramalingam Jayavelu**  
Java Virtual Intern, Infosys Springboard

[contact@linga.engineer](mailto:contact@linga.engineer)

---

**NeuroForge Nexus**  
*Software Delivery Coordination Platform*
