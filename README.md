# NeuroForge Nexus

**Software Delivery Coordination Platform**

NeuroForge Nexus is a modular application built with Spring Boot, PostgreSQL, Keycloak, and Angular 20. It provides centralized authentication, application-level authorization, employee lifecycle management, and project coordination.

## Architecture

### Technology Stack

| Component | Technology |
|---|---|
| Frontend | Angular 20 |
| Backend | Java 25, Spring Boot |
| Database | PostgreSQL |
| Identity Provider | Keycloak 26.0.7 |
| Authentication | OpenID Connect (OIDC) |
| Authorization | PostgreSQL-backed application roles |
| API | REST |
| Persistence | Spring Data JPA, Hibernate |
| Database Migration | Flyway |
| Backend Build | Maven 3.9.15+ |
| Frontend Build | npm |
| Infrastructure | Docker Compose |

### System Architecture

```text
                   Angular 20 Frontend
                     localhost:4200
                           |
                           | OIDC / REST
                           |
              +------------+-------------+
              |                          |
              v                          v
       Keycloak Identity           Spring Boot API
       localhost:8082              localhost:8081
              |                          |
              |                          |
              v                          v
       Identity Management         PostgreSQL
       OIDC / JWT                  localhost:5433
                                         |
                               +---------+---------+
                               |                   |
                               v                   v
                        Application Data    Identity Data
                        Employee/Projects   Keycloak Schema
```

### Responsibility Separation

| Component | Responsibility |
|---|---|
| Angular | User interface, navigation, authentication initiation |
| Spring Boot | Business logic, REST APIs, authorization and validation |
| PostgreSQL | Application roles, employment status, employee profiles, projects and audit records |
| Keycloak | User identities, credentials, OIDC authentication and token issuance |

**Authorization principle:** PostgreSQL is authoritative for application roles and employment status. Keycloak role claims are not used to authorize application API requests.

Every API request is independently authenticated, and application authorization is evaluated against PostgreSQL records.

## Prerequisites

- Docker Desktop using Linux containers
- JDK 25
- Maven 3.9.15 or later
- Node.js 22
- npm

## Project Structure

```text
neuroforge-nexus/
│
├── backend/                 # Spring Boot backend
│
├── frontend/                # Angular 20 frontend
│
├── keycloak/                # Keycloak realm, client and theme configuration
│
├── scripts/                 # Local startup scripts
│
├── docs/                    # Technical documentation
│
├── doc/                     # Milestone documentation
│   └── MILESTONE_ONE.md
│
├── .vscode/                 # VS Code configuration
├── .env.example             # Environment variable template
├── .gitignore
├── docker-compose.yml
└── README.md
```

## Local Development Setup

### 1. Configure Environment Variables

From the repository root, run:

```powershell
Copy-Item .env.example .env
notepad .env
```

Replace example passwords and secrets with local-only development values.

Important configuration requirements:

- `KC_DB_PASSWORD` must match `POSTGRES_PASSWORD` because Keycloak and the application use separate schemas in the same PostgreSQL database. The host-run Spring datasource reads `POSTGRES_PASSWORD` directly.
- `KEYCLOAK_ADMIN_CLIENT_SECRET` must match wherever it is configured. The compose bootstrap assigns this secret to the imported confidential backend client.
- Configure `INITIAL_ADMIN_EMAIL` with the email address intended for the initial administrator.

Do not commit `.env` or production secrets to version control.

### 2. Start Infrastructure

Start PostgreSQL, Keycloak and the bootstrap services:

```powershell
docker compose up -d
```

Check service status:

```powershell
docker compose ps
```

Verify Keycloak realm discovery:

```powershell
curl.exe --fail http://localhost:8082/realms/neuroforge-nexus/.well-known/openid-configuration
```

The infrastructure bootstrap configures:

- PostgreSQL schemas and database connectivity.
- Keycloak realm.
- Public frontend client.
- Confidential backend client.
- Authorization Code Flow with PKCE S256.
- API audience configuration.
- Custom login theme.
- Backend service-account permissions.

### 3. Start the Backend

Open a separate PowerShell terminal from the repository root:

```powershell
.\scripts\start-backend.ps1
```

The script loads the root `.env` into its process before starting Maven. Run the
backend with this script rather than invoking `mvn spring-boot:run` directly:
Maven does not load `.env` itself. The backend uses the shared `POSTGRES_*`
settings from `.env` for its datasource, so Flyway and JPA use the same
credentials as the Docker Compose PostgreSQL service.

The backend starts on:

```text
http://localhost:8081
```

Database migrations are executed by Flyway when the backend starts.

### 4. Start the Frontend

Open another PowerShell terminal:

```powershell
Set-Location frontend

npm ci

Set-Location ..

.\scripts\start-frontend.ps1
```

The Angular application starts on:

```text
http://localhost:4200
```

### 5. Local Service Endpoints

| Component | Endpoint |
|---|---|
| Angular Frontend | http://localhost:4200 |
| Spring Boot API | http://localhost:8081 |
| Keycloak | http://localhost:8082 |
| PostgreSQL | localhost:5433 |
| Swagger UI | http://localhost:8081/swagger-ui.html |

## Authentication and Authorization

### Authentication Flow

The frontend uses the OpenID Connect Authorization Code Flow with PKCE S256.

```text
User
 |
 v
Angular Login
 |
 v
Keycloak Authentication
 |
 v
Access Token (JWT)
 |
 v
Spring Boot API
 |
 v
JWT Validation
 |
 v
PostgreSQL Application Authorization
 |
 v
Authorized API Response
```

### Application Authorization

- Keycloak authenticates user identities and manages credentials.
- Spring Boot validates JWT signatures and required claims.
- PostgreSQL provides the authoritative application role and employment status.
- Application permissions are evaluated independently for every API request.
- Keycloak role claims are not authoritative for application authorization.
- Employees can authenticate with their registered email or Employee ID. Existing Employee IDs are preserved through role changes.

## Initial Administrator Provisioning

The first application administrator is provisioned during deployment before the backend accepts traffic, using `scripts/bootstrap-initial-admin.ps1` (invoked automatically by `scripts/start-backend.ps1`):

1. Configure `INITIAL_ADMIN_EMAIL` and `INITIAL_ADMIN_NAME` in `.env`; optionally set `INITIAL_ADMIN_EXISTING_KEYCLOAK_SUBJECT` to adopt an approved existing Keycloak identity without changing its password.
2. Run `scripts/bootstrap-initial-admin.ps1` (or `scripts/start-backend.ps1`). The idempotent bootstrap job creates or adopts the Keycloak user, sends a Keycloak-hosted password setup email for a newly created identity, assigns `ADMIN` and `ACTIVE` in PostgreSQL, and marks initial setup complete before HTTP traffic is served.
3. The administrator signs in normally through `/login` using the OIDC authorization-code flow with PKCE S256. Authenticated password changes are initiated from `/profile` via Keycloak (`UPDATE_PASSWORD`), and forgotten-password resets use `/forgot-password`.

The Keycloak master-realm bootstrap administrator (`KEYCLOAK_ADMIN`) is an infrastructure operator account and is separate from the NeuroForge application administrator created by this workflow.

Administrator access changes after initial setup use the separate **Transfer Admin Access** workflow. The current administrator remains active until the invited recipient completes registration and authenticates with the invitation. The transfer promotes the recipient and moves the previous administrator to the `DEVELOPER` role in one database transaction.

Set `ADMIN_TRANSFER_ENCRYPTION_KEY` in `.env` to a unique base64-encoded 32-byte key. Generate one in PowerShell with:

```powershell
$bytes = New-Object byte[] 32
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
[Convert]::ToBase64String($bytes)
$rng.Dispose()
```

Keep the key stable across application restarts and while invitation emails are pending retries; it encrypts bearer invitation URLs stored in the email outbox.

**Security restrictions:**

- Public Keycloak user registration must remain disabled.
- Direct Access Grants must remain disabled.
- Initial administrator registration is not a general-purpose registration mechanism.
- Do not repeat initial administrator bootstrap after successful completion.

## Employee Management

Administrators can provision employees through the Employee Management module.

### Employee Provisioning

The provisioning workflow:

1. Accepts employee profile information.
2. Creates the corresponding Keycloak identity through the confidential backend service client.
3. Creates the application employee record in PostgreSQL.
4. Assigns the application role.
5. Maintains the employee's employment status.

The application generates a unique User ID for each employee.

Before provisioning, an administrator must manually verify email ownership and confirm that verification in the provisioning form. Employee IDs remain stable when roles change; the role prefix in an existing ID is not an authorization claim. Ordinary employee provisioning and role changes cannot grant `ADMIN`; use the transfer workflow.

### Employee Credentials

Employee credentials are managed by Keycloak.

Administrators can provision employees, but a Keycloak-hosted password setup email is sent only after an administrator explicitly selects **Send Password Setup**. Employees set their own password on Keycloak; the application never receives it. **Resend Setup Link** does not change an existing password unless the recipient completes the Keycloak action.

Public employee self-registration is unavailable. Employee accounts are created through administrator-controlled provisioning. Administrator transfer remains an invitation-only workflow at `/register-admin`; a new recipient receives a separate Keycloak-hosted password setup email.

Forgot-password remains a separate Keycloak password-reset workflow.

The Keycloak Brevo EmailSenderProvider handles password setup and recovery messages. Verify its sender configuration before relying on email delivery. Employee lifecycle notifications and administrator-transfer invitations use the Spring EmailService and Brevo Transactional Email REST API. SMTP is not used.

For an existing Keycloak realm, run `docker compose run --rm keycloak-bootstrap` to apply the disabled email-verification setting and the configured password policy. Reissuing an employee setup link does not reset or otherwise change the existing password.

### Employment Lifecycle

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

- Employment status is maintained in PostgreSQL.
- Employee records and audit history are retained.
- Employees submit resignation requests; an administrator approves the notice-period transition.
- Administrators may deny requests with an internal reason. A denial leaves employment `ACTIVE` and starts a three-month cooldown; the internal reason is excluded from employee-facing email.
- Administrator accounts remain `ACTIVE`; administrator access must be transferred before an administrator can leave that role.
- The expected last day uses configurable `NOTICE_PERIOD_DAYS` calendar days in `Asia/Kolkata`, defaulting to 90.
- An Azure Function calls the secured backend daily at midnight IST to process due terminations.
- Configure the Function App with `KEYCLOAK_BASE_URL`, `KEYCLOAK_REALM`, `KEYCLOAK_CLIENT_ID=neuroforge-notice-scheduler`, `KEYCLOAK_CLIENT_SECRET`, `NOTICE_TERMINATION_API_URL`, and `NOTICE_TERMINATION_CRON`.
- Store production Brevo and scheduler credentials in Azure Key Vault or an equivalent secret store; the Function App must be able to reach Keycloak and the backend over HTTPS.
- Termination queues Keycloak account deactivation and revokes existing sessions.
- Lifecycle email delivery is asynchronous and retryable; credential delivery still requires an explicit Admin action.
- Employment status changes do not delete employee records.

### Project Assignments

- Administrators and project managers can create and manage projects.
- Project managers can manage projects they own.
- Employee assignments maintain independent active/ended history.
- Project assignments do not modify employment status.

## Database and Persistence

PostgreSQL stores application data and Keycloak identity-provider data in separate schemas.

The application database is responsible for:

- Employee records.
- Application roles.
- Employment status.
- Project information.
- Project assignments.
- Audit records.
- Initial administrator registration state.

Flyway manages application database schema migrations.

Hibernate and Spring Data JPA provide persistence operations.

## Validation and Testing

### Backend Tests

From the repository root:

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

## Environment and Security

- Use environment variables for secrets and deployment-specific configuration.
- Never commit `.env` files containing real credentials.
- Keep the Keycloak backend client confidential.
- Do not enable unrestricted Keycloak service-account permissions.
- Validate JWT signatures and claims on the backend.
- Evaluate application roles and employment status from PostgreSQL.
- Use HTTPS and secure hostname configuration in production.
- Configure persistent storage for PostgreSQL.
- Configure Brevo API credentials and a verified sender before enabling email-dependent lifecycle notifications, credential delivery, or password recovery.
- Store production secrets in Azure Key Vault or an equivalent secret store; do not put credentials in source control.
- Replace all development credentials before deployment.

## Data Persistence and Cleanup

Stop the local services:

```powershell
docker compose down
```

This preserves PostgreSQL data in the Docker volume.

**Warning:** The following command deletes the database volume and all persisted application and Keycloak data:

```powershell
docker compose down -v
```

Do not use it unless a complete local environment reset is intended.

## Documentation

| Document | Description |
|---|---|
| `README.md` | Project architecture and setup |
| `docs/` | Technical documentation |
| `doc/MILESTONE_ONE.md` | Milestone 1 implementation record |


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
