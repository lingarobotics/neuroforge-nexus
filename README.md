# NeuroForge Nexus

**Software Delivery Coordination Platform**

NeuroForge Nexus is a software delivery and workforce-management platform that brings employee lifecycle management, project coordination, sprint and task workflows, CI/CD integrations, code analysis, and container inventory into one application.

The platform is built with Angular 20, Java 25, Spring Boot 4.2.0, PostgreSQL 16, and Keycloak 26.0.7.

Its architecture separates identity management from application authorization. Keycloak authenticates users and issues tokens; the Spring Boot backend validates those tokens and uses PostgreSQL as the authority for application roles, employment status, and permissions.

Development is organized into incremental milestones, with implementation details, architecture decisions, and verification evidence maintained in dedicated documentation.

---

## Architecture

### System Overview

```text
                         Browser
                            |
                            v
                    Angular 20 Frontend
                      localhost:4200
                            |
                +-----------+-----------+
                |                       |
                v                       v
             Keycloak              Spring Boot
          localhost:8082          localhost:8081
                |                       |
                | OIDC / JWT            | JWT validation
                |                       |
                v                       v
         Identity Management      Application Services
                                        |
                           +------------+------------+
                           |            |            |
                           v            v            v
                       PostgreSQL     Kafka       Brevo API
                       localhost:5433  :9092       Email
```

### Architectural Responsibilities

| Component | Responsibility |
|---|---|
| Angular 20 | Application interface, navigation, and authentication initiation |
| Spring Boot 4.2.0 | Business logic, REST APIs, token validation, and authorization |
| PostgreSQL 16 | Application data, roles, employment state, projects, sprints, tasks, and audit records |
| Keycloak 26.0.7 | Identity management, authentication, and token issuance |
| Apache Kafka 3.9.0 | Asynchronous task-event delivery |
| Flyway | Versioned database migrations |
| Brevo | Transactional email delivery |
| Docker Compose | Local infrastructure |
| .NET 10 gateway | Optional Windows Docker Engine connectivity |
| Azure Functions | Separately deployed scheduled employment-termination processing |

**Authorization boundary:** Authentication establishes the user's identity. Application authorization is determined by backend business rules and PostgreSQL records. Frontend role selections and client-supplied identifiers are not trusted as authorization decisions.

For the detailed architecture and design rationale, see the milestone documentation.

---

## Technology Stack

| Area | Technology |
|---|---|
| Frontend | Angular 20 |
| Backend | Java 25, Spring Boot 4.2.0 |
| Database | PostgreSQL 16 |
| Identity | Keycloak 26.0.7 |
| Authentication | OpenID Connect, Authorization Code Flow with PKCE S256 |
| API | REST |
| Persistence | Spring Data JPA, Hibernate |
| Migrations | Flyway |
| Event processing | Apache Kafka 3.9.0 |
| Backend build | Maven 3.9.15+ |
| Frontend build | Node.js 22, npm |
| Infrastructure | Docker Compose |
| Email | Brevo Transactional Email API |
| Optional Docker gateway | .NET 10 |

---

## Project Milestones

### Milestone 1: Identity and Workforce Management

Established the application foundation:

- Keycloak-based authentication.
- Employee provisioning and management.
- Application roles and authorization.
- Employment lifecycle and resignation workflows.
- Initial administrator provisioning and transfer.
- Project management and team membership.
- Email notifications and lifecycle processing.

### Milestone 2: Sprint and Task Coordination

Extended the application with project-delivery workflows:

- Sprint creation and management.
- Task creation, assignment, and tracking.
- Kanban workflow with status transitions.
- Task history and sprint progress reporting.
- Kafka-based asynchronous task-event processing.
- Transactional outbox persistence and delivery.

### Milestone 3: Engineering Delivery and DevOps Integration

Extended the platform into software delivery coordination:

- GitHub Actions integration.
- Jenkins connection and pipeline execution.
- SonarQube code analysis and quality-gate information.
- Execution tracking, correlation, and evidence reconciliation.
- Docker Engine connectivity and container observability.
- OCI registry image and tag inventory.

OCI registry inventory is currently read-only. Historical registry-publication behavior is documented separately and should not be interpreted as the current inventory capability.

See the milestone-specific documentation for implementation details and verification records.

---

## Repository Structure

```text
neuroforge-nexus/
│
├── backend/                  # Spring Boot application
├── frontend/                 # Angular application
├── gateway/                  # Optional Windows Docker gateway
├── keycloak/                 # Realm, bootstrap, and theme
├── azure-functions/          # Azure Functions project
├── infra/                    # Infrastructure configuration
├── scripts/                  # Local startup and bootstrap scripts
│
├── docs/
│   ├── engineering-governance/
│   └── milestones/
│       ├── milestone-one/
│       ├── milestone-two/
│       └── milestone-three/
│           ├── github-actions/
│           ├── jenkins/
│           ├── sonarqube/
│           └── docker/
│
├── .vscode/
├── .env.example
├── .gitignore
├── docker-compose.yml
└── README.md
```

The README provides the project entry point. Detailed implementation documentation is maintained under `docs/`.

---

## Local Development Setup

### Prerequisites

Install:

- Docker Desktop with Linux containers.
- JDK 25.
- Maven 3.9.15 or later.
- Node.js 22.
- npm.

### 1. Configure the Environment

From the repository root:

```powershell
Copy-Item .env.example .env
notepad .env
```

Replace example values with local development credentials.

Important configuration includes:

| Variable | Purpose |
|---|---|
| `POSTGRES_PASSWORD` | PostgreSQL database password |
| `KC_DB_PASSWORD` | Keycloak database password |
| `KEYCLOAK_ADMIN_PASSWORD` | Local Keycloak infrastructure administrator |
| `KEYCLOAK_ADMIN_CLIENT_SECRET` | Confidential backend client secret |
| `INITIAL_ADMIN_EMAIL` | Initial application administrator |
| `ADMIN_TRANSFER_ENCRYPTION_KEY` | Administrator-transfer invitation encryption |
| `CICD_CREDENTIAL_ENCRYPTION_KEY` | Encrypted CI/CD provider credentials |
| `BREVO_API_KEY` | Transactional email integration |

GitHub App, SonarQube, and Jenkins settings are required only when configuring their respective integrations.

Keep `.env`, private keys, API tokens, and other real credentials out of source control.

For the complete configuration reference, see [Development Environment](docs/DEVELOPMENT_ENVIRONMENT.md) and [M3 Security and Setup](docs/milestones/milestone-three/M3_SECURITY_AND_SETUP.md).

### 2. Start Infrastructure

```powershell
docker compose up -d --build
docker compose ps
```

The local infrastructure includes PostgreSQL, Keycloak, Keycloak bootstrap components, and Kafka.

Verify Keycloak discovery:

```powershell
curl.exe --fail http://localhost:8082/auth/realms/neuroforge-nexus/.well-known/openid-configuration
```

### 3. Start the Backend

From the repository root:

```powershell
.\scripts\start-backend.ps1
```

Backend endpoint:

```text
http://localhost:8081
```

The startup script loads the root `.env` into the process environment and prepares the initial application administrator.

Flyway applies pending migrations during startup. Hibernate validates the resulting schema.

### 4. Start the Frontend

Open another PowerShell terminal:

```powershell
.\scripts\start-frontend.ps1
```

For a fresh dependency installation:

```powershell
Set-Location frontend
npm ci
```

Frontend endpoint:

```text
http://localhost:4200
```

### Local Endpoints

| Service | Address |
|---|---|
| Angular | `http://localhost:4200` |
| Spring Boot API | `http://localhost:8081` |
| Swagger UI | `http://localhost:8081/swagger-ui/index.html` |
| Backend health | `http://localhost:8081/actuator/health` |
| Keycloak | `http://localhost:8082/auth` |
| PostgreSQL | `localhost:5433` |
| Kafka | `localhost:9092` |

Swagger UI availability depends on backend configuration.

For complete startup, infrastructure, and troubleshooting instructions, see [Development Environment](docs/DEVELOPMENT_ENVIRONMENT.md).

---

## Authentication and Authorization

NeuroForge Nexus uses OpenID Connect Authorization Code Flow with PKCE S256.

The authentication flow is:

1. Angular redirects the user to Keycloak.
2. Keycloak authenticates the user.
3. Angular receives the authentication result through the OIDC flow.
4. Angular sends access tokens with protected API requests.
5. Spring Boot validates token signature, issuer, expiration, and audience.
6. Backend services evaluate application permissions using PostgreSQL.

The application uses two principal Keycloak clients:

| Client | Type | Responsibility |
|---|---|---|
| `neuroforge-client` | Public | Browser authentication |
| `neuroforge-backend` | Confidential | Backend identity-management operations |

The backend remains the authorization authority. Selecting an application role in the frontend does not grant that role.

Public registration and Direct Access Grants must remain disabled.

Detailed configuration and security decisions are maintained in [Keycloak Configuration](docs/KEYCLOAK_CONFIGURATION.md) and [M3 Security and Setup](docs/milestones/milestone-three/M3_SECURITY_AND_SETUP.md).

---

## Core Application Workflows

### Workforce Management

Administrators provision employee accounts and assign application roles. Keycloak manages credentials, while PostgreSQL maintains employee records, roles, and employment status.

The employment lifecycle supports:

```text
ACTIVE
  |
  v
IN_NOTICE_PERIOD
  |
  v
TERMINATED
```

Resignation requests, notice-period processing, administrator restrictions, and termination notifications are handled through backend workflows.

### Project and Sprint Coordination

Projects maintain ownership and team membership. Sprints belong to projects and organize planned delivery work.

Authorized users can create and manage sprints, inspect progress, and complete sprint workflows.

### Task Management

Tasks belong to sprints and support assignment, priority, story points, and status history.

The Kanban workflow provides:

```text
+-------------+-------------+-------------+
|    TO DO    | IN PROGRESS |    DONE     |
+-------------+-------------+-------------+
|    Tasks    |    Tasks    |    Tasks    |
+-------------+-------------+-------------+
```

Task updates are persisted through backend APIs. Sprint metrics are derived from stored task and status-history data.

### Engineering Delivery

Milestone 3 adds provider integrations and operational workspaces for CI/CD, code analysis, and container inventory.

Provider configuration, execution, reconciliation, and inventory operations remain subject to backend authorization.

Detailed workflows and API contracts are maintained in the M3 documentation.

---

## Event Processing

Milestone 2 uses Apache Kafka for asynchronous task-event delivery.

The application follows a transactional outbox pattern:

```text
Task API Request
       |
       v
   Task Service
       |
       v
 Database Transaction
       |
       +-------------------+
       |                   |
       v                   v
  Update Task        Insert Outbox Event
       |                   |
       +---------+---------+
                 |
                 v
          Transaction Commit
                 |
                 v
           Outbox Worker
                 |
                 v
             Kafka
                 |
                 v
     neuroforge.task.events
```

The outbox ensures that task changes and their corresponding event records are committed together.

Kafka transports events; PostgreSQL remains the source of truth for application state.

---

## Database and Persistence

PostgreSQL stores application data and Keycloak data in separate schemas.

Flyway manages incremental application schema changes. Hibernate validates the schema against entity mappings rather than automatically modifying it.

The migration history includes:

- Milestone 1 application foundations.
- V8 sprint, task, status-history, and Kafka outbox structures.
- V9-V14 historical M3 UUID schema and compatibility changes.
- V15 core M3 CI/CD and DevOps entities.
- V16-V21 code analysis, Docker observability, evidence/provenance, and OCI registry inventory.

Migration files in source control do not prove that a database has applied them. Verify the relevant database's Flyway history.

---

## Testing and Validation

Run the following from the repository root unless otherwise specified.

### Backend Tests

```powershell
mvn -f backend/pom.xml test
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

### Docker Compose Validation

```powershell
docker compose config --quiet
```

### Backend Health

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
```

A successful build or automated test does not establish that every external integration works at runtime. Live verification results and outstanding checks are maintained in the relevant milestone verification documents.

---

## Security Considerations

The following principles govern the application:

- Keep real credentials and private keys out of source control.
- Keep confidential Keycloak secrets on the backend.
- Use Authorization Code Flow with PKCE S256 for browser authentication.
- Validate JWT signature, issuer, expiration, and audience.
- Use PostgreSQL as the authority for application roles and employment status.
- Enforce authorization in backend services.
- Keep administrator provisioning separate from ordinary employee provisioning.
- Preserve administrator-transfer validation.
- Use HTTPS and appropriate hostname configuration in production.
- Maintain database backups and persistent storage.
- Store production secrets in Azure Key Vault or an equivalent secret-management service.

---

## Stopping the Environment

Stop local services without deleting persistent data:

```powershell
docker compose down
```

To remove containers, networks, and persistent volumes:

```powershell
docker compose down -v
```

**Warning:** The second command removes persisted PostgreSQL data, including application and Keycloak data. Use it only when a complete local reset is intended.

---

## Technical Documentation

The project documentation is organized by responsibility and milestone.

### Development and Architecture

| Document | Coverage |
|---|---|
| [Development Environment](docs/DEVELOPMENT_ENVIRONMENT.md) | Local setup, configuration, and startup |
| [Keycloak Configuration](docs/KEYCLOAK_CONFIGURATION.md) | Realm, clients, and identity integration |
| `docs/engineering-governance/` | Engineering standards and governance |

### Milestone 1: Workforce Foundation

Location: `docs/milestones/milestone-one/`

Covers architecture, system design decisions, functional workflows, notifications, and verification.

### Milestone 2: Sprint and Task Coordination

Location: `docs/milestones/milestone-two/`

Covers sprint and task architecture, permissions, API contracts, database structures, and Kafka event processing.

### Milestone 3: Engineering Delivery and DevOps

| Document | Coverage |
|---|---|
| [Implementation Overview](docs/milestones/milestone-three/M3_IMPLEMENTATION_OVERVIEW.md) | M3 scope and implementation |
| [Architecture Decision Record](docs/milestones/milestone-three/M3_ARCHITECTURE_DECISION_RECORD.md) | Architecture decisions |
| [Integrations and API](docs/milestones/milestone-three/M3_INTEGRATIONS_AND_API.md) | Provider integrations and API contracts |
| [Backend and Database](docs/milestones/milestone-three/M3_BACKEND_AND_DATABASE.md) | Backend workflows and persistence |
| [Frontend Operations](docs/milestones/milestone-three/M3_FRONTEND_OPERATIONS.md) | Frontend workspaces and authorization boundaries |
| [Schema Reference](docs/milestones/milestone-three/M3_SCHEMA_REFERENCE.md) | M3 database schema |
| [Security and Setup](docs/milestones/milestone-three/M3_SECURITY_AND_SETUP.md) | Configuration and security |
| [Verification and Traceability](docs/milestones/milestone-three/M3_VERIFICATION_AND_TRACEABILITY.md) | Verification evidence and outstanding checks |

**Integration-specific references**

- GitHub Actions: `docs/milestones/milestone-three/github-actions/`
- Jenkins: `docs/milestones/milestone-three/jenkins/`
- SonarQube: `docs/milestones/milestone-three/sonarqube/`
- Docker architecture and engine: `docs/milestones/milestone-three/docker/architecture/` and `docker/engine/`
- OCI registry inventory: `docs/milestones/milestone-three/docker/registry/OCI_REGISTRY.md`
- Historical registry publication: `docs/milestones/milestone-three/docker/registry/M3_REGISTRY_PUBLICATION.md`

Each integration guide owns its detailed setup, implementation boundaries, API behavior, and verification information. The README remains the navigation entry point rather than a duplicate implementation manual.

---

## Author

**Ramalingam Jayavelu**  
Java Virtual Intern, Infosys Springboard

[contact@linga.engineer](mailto:contact@linga.engineer)  
[Portfolio](https://linga.engineer) · [GitHub](https://github.com/lingarobotics)

---

**NeuroForge Nexus**  
*Software Delivery Coordination Platform*