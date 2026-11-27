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

- `POSTGRES_PASSWORD`, `KC_DB_PASSWORD`, and `SPRING_DATASOURCE_PASSWORD` must match because Keycloak and the application use separate schemas in the same PostgreSQL database.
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

## Initial Administrator Provisioning

The first application administrator is established through a controlled, one-time registration process.

1. Create the intended administrator identity in Keycloak using the local Keycloak administrator.
2. Use the exact email configured through `INITIAL_ADMIN_EMAIL`.
3. Confirm the account's email in Keycloak for local development.
4. Open:

   `http://localhost:4200/register-admin`

5. Enter the configured email and authenticate through Keycloak.
6. The backend validates the signed token email against the deployment configuration.
7. The backend claims the singleton PostgreSQL registration record under a database lock.
8. Only the first successful registration receives the `ADMIN` application role.

Subsequent registration attempts return a conflict.

**Security restrictions:**

- Public Keycloak user registration must remain disabled.
- Direct Access Grants must remain disabled.
- Initial administrator registration is not a general-purpose registration mechanism.
- Do not repeat initial administrator registration after successful completion.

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

### Employee Credentials

Employee credentials are managed by Keycloak.

Employee provisioning creates the identity and application account, but does not guarantee that an activation email has been delivered.

Before an employee can sign in, a password must be established in Keycloak.

For local development, an administrator may set an initial password through the Keycloak Admin Console.

Email-based activation and password recovery require valid Keycloak SMTP configuration.

### Employment Lifecycle

Supported employment transitions:

```text
ACTIVE
   |
   v
IN_NOTICE_PERIOD
   |
   v
NOT_EMPLOYED
```

- Employment status is maintained in PostgreSQL.
- Employee records and audit history are retained.
- The final transition queues a retryable Keycloak account deactivation.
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
- Configure SMTP before enabling email-dependent account activation and password recovery.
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