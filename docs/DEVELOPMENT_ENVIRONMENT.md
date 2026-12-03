# Development Environment and Local Infrastructure

**Project:** NeuroForge Nexus  
**Milestone:** 01  
**Document Type:** Infrastructure and Development Environment Record  
**Environment:** Local Development  
**Database:** PostgreSQL 16  
**Identity Provider:** Keycloak 26

---

## 1. Infrastructure Overview

NeuroForge Nexus uses a deliberately simple local infrastructure for Milestone One.

The environment consists of:

- One PostgreSQL 16 instance.
- One Keycloak 26 instance.
- One Spring Boot backend running on the host.
- One Angular frontend running on the host.

Docker Compose manages the database and identity-provider infrastructure, while the application services run directly on the development machine.

There are no additional microservices, distributed databases, message brokers or orchestration platforms in this milestone.

The objective is to maintain a predictable development environment without introducing infrastructure complexity that the current application does not require.

## 2. Local Infrastructure Architecture

The local environment is organized as follows:

```text
                  Developer Machine
                         |
             +-----------+-----------+
             |                       |
         Angular                 Spring Boot
        Port 4200                Port 8081
             |                       |
             |                       |
             +-----------+-----------+
                         |
                  PostgreSQL 16
                   Port 5433
                         |
              +----------+----------+
              |                     |
        neuroforge               keycloak
        schema                  schema
              |                     |
       Application Data       Keycloak Data
                                    |
                                 Keycloak
                                 Port 8082
```

The application backend communicates with PostgreSQL through the host connection, while Keycloak runs as a container and communicates with the database through Docker's internal service networking.

## 3. Infrastructure Components

| Component | Host Port | Execution | Responsibility |
|---|---:|---|---|
| PostgreSQL 16 | 5433 | Docker | Application and identity persistence |
| Keycloak 26 | 8082 | Docker | Identity and authentication |
| Spring Boot | 8081 | Host | REST APIs and business logic |
| Angular | 4200 | Host | Application interface |

### 3.1 PostgreSQL

PostgreSQL 16 provides the persistence layer for NeuroForge Nexus.

A single PostgreSQL server hosts two separate schemas:

- `neuroforge`: Application data.
- `keycloak`: Identity-provider data.

The application schema stores:

- Application users.
- Application roles.
- Employment status.
- Project membership.
- Audit records.
- Identity deactivation outbox records.

The Keycloak schema is used by Keycloak for its own persistence.

### 3.2 Keycloak

Keycloak 26 runs as a Docker container and is exposed through:

`http://localhost:8082`

The configured realm is `neuroforge-nexus`.

The realm configuration, including the public Angular client and confidential backend client, is imported through the Docker Compose initialization process.

The backend client secret and required service-account permissions are supplied through environment configuration during bootstrap.

See [Keycloak Configuration](keycloak-configuration.md) for the complete identity and authentication design.

### 3.3 Spring Boot Backend

The Spring Boot application runs directly on the development machine.

Its local endpoint is:

`http://localhost:8081`

The backend connects to PostgreSQL using the host address `localhost` and the configured database port.

The startup script:

`scripts/start-backend.ps1`

loads environment variables from the root `.env` file before invoking Maven.
Use this script instead of running Maven directly, because Maven does not load
`.env`. The backend datasource derives its host, port, database, username and
password from the shared `POSTGRES_*` settings used by Docker Compose.

Flyway manages database schema migrations during application startup.

### 3.4 Angular Frontend

The Angular application runs directly on the development machine.

Its local endpoint is:

`http://localhost:4200`

The frontend uses:

`frontend/src/assets/config.json`

for its runtime application configuration.

This separates the frontend's API and identity-provider endpoint configuration from its application source code.

## 4. Port Allocation

PostgreSQL uses host port `5433` instead of the conventional `5432`.

This decision was made because the development environment already has a PostgreSQL listener using port `5432`.

Rather than stopping or modifying the existing PostgreSQL installation, the Docker database is exposed through port `5433`.

The resulting connection arrangement is:

| Connection | Host | Port |
|---|---|---:|
| PostgreSQL from Spring Boot | `localhost` | 5433 |
| PostgreSQL from Docker services | PostgreSQL service DNS | 5432 |
| Keycloak from browser | `localhost` | 8082 |
| Spring Boot API | `localhost` | 8081 |
| Angular application | `localhost` | 4200 |

### Alternative port configuration

If host port `5432` becomes available, the PostgreSQL host mapping can be changed through:

`POSTGRES_PORT=5432`

The host-run Spring datasource reads the same `POSTGRES_PORT` value. The
internal Docker service port remains `5432`; changing the host mapping does not
change Docker-internal service communication.

## 5. Database Isolation Strategy

Although the application and Keycloak share one PostgreSQL server, they do not share the same database schema.

The separation is:

```text
PostgreSQL 16
    |
    +-- neuroforge
    |      |
    |      +-- Application tables
    |      +-- Employee records
    |      +-- Project records
    |      +-- Audit records
    |      +-- Deactivation outbox
    |
    +-- keycloak
           |
           +-- Keycloak-managed persistence
```

### Why separate schemas?

The application and identity provider have different data responsibilities.

Using separate schemas provides logical isolation without introducing another PostgreSQL instance.

The dedicated `neuroforge` schema also avoids adopting or modifying pre-existing tables in PostgreSQL's `public` schema.

This approach provides a balance between infrastructure simplicity and data organization.

**Trade-off:** Both systems share the same PostgreSQL server and its underlying infrastructure. Schema separation provides logical organization, not complete server-level isolation.

## 6. Environment Configuration

The project uses a root-level `.env` file for local environment configuration.

The committed `.env.example` provides the expected configuration structure.

The actual `.env` file contains local values and credentials and must not be committed to Git.

### Configuration responsibilities

| Configuration | Consumer |
|---|---|
| PostgreSQL credentials and port | Docker Compose and host-run Spring datasource |
| Keycloak administrator credentials | Docker Compose bootstrap |
| Backend confidential client secret | Keycloak bootstrap and Spring Boot |
| Initial administrator email | Spring Boot |

### How configuration is loaded

**Docker Compose**

Docker Compose reads the root `.env` file for variable interpolation in `docker-compose.yml`.

The resolved values are passed to the appropriate containers through their environment configuration.

**Spring Boot**

The backend startup script explicitly reads `.env` and loads its values into the PowerShell process environment before launching Maven.

The Spring Boot application receives these values through its environment-based configuration.

**Angular**

The Angular frontend uses its dedicated runtime configuration file at `frontend/src/assets/config.json`.

The frontend does not automatically inherit the root `.env` file.

This separation ensures that browser configuration and server-side secrets are handled differently.

## 7. Container Networking

Docker Compose provides an internal network for the infrastructure containers.

Services running inside Docker communicate through their configured service names rather than using `localhost`.

For example:

- Keycloak connects to PostgreSQL using the PostgreSQL service DNS name.
- Spring Boot connects to PostgreSQL using `localhost` because the backend runs directly on the host.

This distinction is important.

Inside a container, `localhost` refers to that particular container. It does not refer to another container or the developer's host machine.

The host-run backend therefore uses the published PostgreSQL host port, while Keycloak uses Docker's internal database connection.

## 8. Data Persistence

PostgreSQL data is persisted through the Docker volume:

`nexus-postgres-data`

This volume preserves database contents across ordinary container restarts and recreation.

The following commands have different effects:

| Command | Effect |
|---|---|
| `docker compose stop` | Stops containers without removing them |
| `docker compose down` | Removes containers and networks while retaining named volumes |
| `docker compose down -v` | Removes containers, networks and associated named volumes |

**Important:** `docker compose down -v` intentionally removes persisted database data.

It should not be used as a routine troubleshooting command when application or Keycloak data must be preserved.

## 9. Startup and Validation

The root `README.md` is the primary entry point for local setup, PowerShell startup commands and validation procedures.

The startup sequence is:

1. Prepare the root `.env` file.
2. Start PostgreSQL and Keycloak through Docker Compose.
3. Start Spring Boot using `scripts/start-backend.ps1`.
4. Start Angular using `scripts/start-frontend.ps1`.
5. Verify the application, backend and authentication endpoints.

The local application endpoints are:

| Component | URL |
|---|---|
| Angular | `http://localhost:4200` |
| Spring Boot | `http://localhost:8081` |
| Keycloak | `http://localhost:8082` |
| Keycloak Admin Console | `http://localhost:8082/admin` |

Database migrations are executed through Flyway when Spring Boot starts.

The root README contains the operational commands and validation steps so that this document can remain focused on infrastructure architecture and configuration decisions.

## 10. Infrastructure Decisions and Trade-offs

| Decision | Reason | Trade-off |
|---|---|---|
| Single PostgreSQL instance | Reduce local infrastructure complexity | Shared database-server resources |
| Separate database schemas | Organize application and identity data independently | Logical rather than physical isolation |
| PostgreSQL host port 5433 | Avoid conflict with existing port 5432 listener | Non-default host port |
| Keycloak in Docker | Consistent identity-provider environment | Requires Docker infrastructure |
| Spring Boot on host | Simplify local development and debugging | Backend is not containerized |
| Angular on host | Simplify frontend development and hot reload | Frontend is not containerized |
| Runtime Angular configuration | Separate deployment endpoints from source code | Configuration must be maintained separately |
| Persistent PostgreSQL volume | Preserve local application and identity data | Explicit cleanup is required when resetting the environment |

These decisions are appropriate for the current local development scope. They do not imply that the same execution arrangement must be retained in production.

## 11. Scope and Production Considerations

The current environment is a local development setup.

It is not a production deployment architecture.

The following are outside the current infrastructure scope:

- Production server provisioning.
- Public domain and DNS configuration.
- TLS termination and HTTPS.
- Production-grade secrets management.
- High availability and database replication.
- Distributed infrastructure.
- Production backup and recovery procedures.
- Centralized production monitoring.

These concerns should be addressed when preparing the production deployment architecture rather than introducing them prematurely into the current development environment.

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
