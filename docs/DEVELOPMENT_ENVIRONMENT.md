# Development Environment

## 1. Purpose

This document describes the local development environment for NeuroForge Nexus, including its infrastructure, application services, configuration sources, startup order, and data persistence.

It is intended to help a developer reproduce the local environment without exposing private credentials or changing an existing working setup.

## 2. Local environment overview

NeuroForge Nexus uses Docker Compose for its infrastructure dependencies. The Spring Boot backend and Angular frontend run directly on the development machine.

| Component | Technology | Local access |
|---|---|---|
| Frontend | Angular 20 | `http://localhost:4200` |
| Backend | Spring Boot | `http://localhost:8081` |
| API base path | REST API | `http://localhost:8081/api/v1` |
| Identity provider | Keycloak 26.0.7 | Browser-facing URL: `http://localhost:4200/auth` |
| PostgreSQL | PostgreSQL 16 | Host port `5433` |

The local environment consists of:

- One PostgreSQL database container.
- One Keycloak container.
- One one-shot Keycloak bootstrap container.
- One Spring Boot backend process running on the host.
- One Angular development server running on the host.

The backend and frontend are not started as Docker Compose services in this setup.

## 3. Infrastructure architecture

### 3.1 PostgreSQL

Docker Compose runs PostgreSQL using `postgres:16-alpine`.

| Setting | Configuration |
|---|---|
| Container name | `nexus-postgres` |
| Container port | `5432` |
| Default host port | `5433` |
| Database | `neuroforge` |
| Persistent volume | `nexus-postgres-data` |
| Network | `nexus-network` |

The database is shared by the application and Keycloak, with separate schemas:

- `neuroforge`: application data.
- `keycloak`: Keycloak identity-provider data.

The Keycloak schema initialization script is mounted from `keycloak/init-keycloak-schema.sql`.

The host-run Spring Boot backend connects through the published PostgreSQL host port. Keycloak connects to PostgreSQL through the Compose service hostname and internal container port.

For the current single-database topology, the PostgreSQL password used by the backend and the Keycloak database connection must be consistent. The Compose configuration exposes these as `POSTGRES_PASSWORD` and `KC_DB_PASSWORD`; configure them with the same database password.

### 3.2 Keycloak

Docker Compose builds and runs the custom Keycloak image:

- Base Keycloak version: `26.0.7`.
- Custom image: `neuroforge-keycloak:26.0.7-brevo`.
- Dockerfile: `keycloak/email-sender-brevo/Dockerfile`.
- Custom email provider source: `keycloak/email-sender-brevo/`.

Keycloak is configured with:

- Realm: `neuroforge-nexus`.
- Frontend public client: `neuroforge-client`.
- HTTP container port: `8080`.
- Relative path: `/auth`.
- Browser-facing hostname: `http://localhost:4200/auth`.
- PostgreSQL schema: `keycloak`.

The realm configuration is mounted from `keycloak/realm-config.json` and imported when Keycloak starts with `--import-realm`.

The import option provides startup-time realm import behavior. It should not be interpreted as continuous synchronization of every existing realm setting with the JSON file.

### 3.3 Keycloak bootstrap container

The `keycloak-bootstrap` Compose service is a separate, one-shot container. It waits for Keycloak's health check and then runs `keycloak/bootstrap.sh`.

Its responsibilities are distinct from the Spring Boot initial-administrator bootstrap. The script configures Keycloak-side clients and related integration settings, including the backend and notice-scheduler client credentials.

The container is configured to run once and does not represent a continuously running application service.

### 3.4 Application services

The Spring Boot backend runs on the host, normally at `http://localhost:8081`.

The Angular development server runs on the host, normally at `http://localhost:4200`.

The frontend obtains its runtime URLs and Keycloak client configuration from:

`frontend/src/assets/config.json`

The Angular development proxy is configured in:

`frontend/src/proxy.conf.json`

## 4. Keycloak URL and authentication routing

The browser-facing Keycloak base URL is:

`http://localhost:4200/auth`

The frontend uses this URL from `config.json`. The Angular development server proxies requests under `/auth` to the Keycloak container at `http://localhost:8082`, preserving the `/auth` path.

The relevant local URLs are:

| Purpose | URL |
|---|---|
| Browser-facing Keycloak base | `http://localhost:4200/auth` |
| Internal Docker Keycloak base | `http://keycloak:8080/auth` |
| Host-published Keycloak base | `http://localhost:8082/auth` |
| Backend JWT issuer default | `http://localhost:4200/auth/realms/neuroforge-nexus` |
| Backend direct JWKS default | `http://localhost:8082/auth/realms/neuroforge-nexus/protocol/openid-connect/certs` |

The host-run backend uses the host-published Keycloak URL for direct JWKS retrieval. It must not use the Docker-only service hostname `keycloak` because the backend runs outside the Compose network.

The issuer and JWKS values are independently configurable through `KEYCLOAK_ISSUER_URI` and `KEYCLOAK_JWKS_URI`. The issuer configured in the backend must match the `iss` claim in access tokens. The JWKS URL must resolve to the signing keys for that issuer.

These URLs describe the intended local configuration. The actual discovery document, token issuer claim, and endpoint responses require a running Keycloak instance to verify.

### 4.1 Frontend authentication configuration

The checked-in `frontend/src/assets/config.json` provides:

- Keycloak base URL.
- Realm name.
- Public client ID.
- Backend API base URL.

The frontend uses the public Keycloak client with Authorization Code Flow and PKCE. The client is not configured to use a frontend client secret.

The browser reaches Keycloak through the Angular `/auth` proxy during local development. The proxy forwards the path to the Keycloak host port without removing the `/auth` prefix.

### 4.2 Backend token validation

The backend validates JWT access tokens using the configured issuer and JWKS endpoint. It also validates the configured audience.

Application authorization roles are resolved from the application's PostgreSQL data. The frontend must not be treated as the authority for application roles.

## 5. Environment configuration

### 5.1 Local `.env`

The root `.env` supplies local configuration to Docker Compose and the backend startup workflow.

It contains private credentials and environment-specific values. It must remain untracked and must not be committed, copied into documentation, or shared in logs or screenshots.

Do not replace or regenerate a working `.env` merely to match the example template. Preserve existing local credentials and values unless a deliberate configuration change is required.

### 5.2 `.env.example`

The root `.env.example` is the safe reference template for the variables consumed by the repository's local startup and application configuration.

It is not a copy of a developer's actual `.env`. Placeholder values must be replaced with locally configured values before starting services that require them.

The template is organized around the following groups:

- PostgreSQL connection and host-port settings.
- Keycloak container and bootstrap credentials.
- Backend ports and authentication configuration.
- Initial-administrator bootstrap settings.
- Deactivation, notice-period, and email-outbox policies.
- Brevo email integration.
- Admin-transfer invitation encryption.

For the current Compose topology:

- `POSTGRES_PASSWORD` is used by the PostgreSQL container and the backend datasource.
- `KC_DB_PASSWORD` is used by Keycloak's PostgreSQL connection and must match the same database password.
- `KEYCLOAK_ADMIN_PASSWORD` is required for Keycloak's bootstrap administrator.
- `KEYCLOAK_ADMIN_CLIENT_SECRET` must match the configured confidential backend client.
- `NOTICE_TIMER_CLIENT_SECRET` must match the configured notice-scheduler client.

The backend's deactivation polling interval is configured in milliseconds through `DEACTIVATION_POLL_INTERVAL_MS`.

`ADMIN_TRANSFER_ENCRYPTION_KEY` must contain valid base64-encoded 32-byte key material before admin-transfer invitation encryption can operate. A placeholder in `.env.example` is not usable key material. Generate and keep the actual key privately; do not commit it.

Brevo settings are needed when the corresponding email delivery or webhook functionality is used. A successful application startup does not by itself prove that email delivery is configured.

### 5.3 Configuration sources that are not root `.env` settings

Not every setting belongs in the root `.env.example`.

- Angular browser runtime configuration is supplied by `frontend/src/assets/config.json`.
- Angular development proxy behavior is supplied by `frontend/src/proxy.conf.json`.
- Keycloak container settings such as its relative path, hostname, database type, and proxy-header behavior are fixed directly in `docker-compose.yml` in the current setup.
- Azure Function settings are configured as Azure Function App settings and through the Bicep deployment. They are not local Spring Boot or Docker Compose settings.

Changing a root `.env` value does not automatically rewrite the Angular static runtime JSON or the Azure Function App configuration.

## 6. Startup order

Start the local environment in dependency order.

### Step 1: Start infrastructure

From the repository root, start the Compose services:

```powershell
docker compose up -d --build
```

This starts PostgreSQL and Keycloak, and runs the Keycloak bootstrap service after Keycloak becomes healthy.

Check service status:

```powershell
docker compose ps
```

Wait for PostgreSQL and Keycloak health checks to pass before starting the backend.

### Step 2: Start the backend

Use the repository's backend startup script:

```powershell
.\scripts\start-backend.ps1
```

The script loads the root `.env` before starting Maven and supports the configured initial-administrator bootstrap mode.

The backend uses the host PostgreSQL and Keycloak endpoints, not Compose-only DNS names.

### Step 3: Start the frontend

In a separate PowerShell terminal:

```powershell
cd frontend
npm install
npm start
```

The Angular development server uses port `4200` and the configured development proxy.

If dependencies are already installed, `npm install` is not normally needed on every start.

## 7. Persistence and safe shutdown

PostgreSQL data is persisted in the named Docker volume:

`nexus-postgres-data`

Stopping containers does not delete this volume.

Common commands:

Stop running Compose services:

```powershell
docker compose stop
```

Stop and remove Compose containers and network while preserving named volumes:

```powershell
docker compose down
```

Remove Compose containers, network, and named volumes:

```powershell
docker compose down -v
```

**Warning:** `docker compose down -v` deletes the PostgreSQL volume and its persisted database data. Do not use it as a routine troubleshooting or restart command.

The Keycloak realm and application records are stored in PostgreSQL. Removing the database volume can therefore remove both application and identity-provider data.

## 8. Local configuration versus deployment

This document describes the local development topology. It does not define a production deployment.

Production deployment requires environment-specific decisions for:

- Public HTTPS hostnames and trusted proxy configuration.
- Database hosting, credentials, backups, and network access.
- Keycloak hostname and issuer configuration.
- Secret storage and rotation.
- Email provider credentials and sender-domain configuration.
- Backend and frontend hosting.
- Azure Function App settings, managed identity, and Key Vault references.

Do not copy local `localhost` URLs into a deployed environment.

The notice-termination timer is deployed separately as an Azure Function. Its application settings include the Keycloak base URL, realm, scheduler client ID and secret, backend termination API URL, and timer schedule. The Bicep deployment also configures Azure Functions host/runtime and identity-based storage settings. These Azure settings are managed through the Azure deployment configuration, not the root local `.env.example`.

## 9. Configuration files

| File | Responsibility |
|---|---|
| `docker-compose.yml` | Local PostgreSQL, Keycloak, bootstrap container, ports, volumes, and network |
| `.env.example` | Safe template for consumed local environment variables |
| `.env` | Private local environment configuration; do not commit |
| `keycloak/realm-config.json` | Keycloak realm import configuration |
| `keycloak/bootstrap.sh` | Keycloak-side client and integration bootstrap |
| `keycloak/init-keycloak-schema.sql` | Keycloak PostgreSQL schema initialization |
| `frontend/src/assets/config.json` | Angular runtime API and Keycloak configuration |
| `frontend/src/proxy.conf.json` | Angular development proxy |
| `backend/src/main/resources/application.yml` | Spring Boot configuration and environment-variable defaults |
| `scripts/start-backend.ps1` | Loads local environment and starts backend |
| `scripts/bootstrap-initial-admin.ps1` | Initial-administrator bootstrap workflow |
| `infra/azure/notice-termination-timer.bicep` | Azure timer infrastructure and app settings |

## 10. Verification boundaries

Configuration files describe intended settings; they do not prove that every integration is currently reachable.

The following require a running environment to verify:

- PostgreSQL accepts connections with the configured credentials.
- Keycloak's discovery document advertises the expected issuer and endpoints.
- Access tokens contain the expected issuer and audience.
- The backend can retrieve signing keys and validate tokens.
- Keycloak bootstrap completes successfully against the configured realm.
- Email delivery and webhook authentication work with the configured provider credentials.
- Azure timer execution and its connection to the deployed backend work.

Record runtime verification separately in the milestone verification documentation. Do not mark an integration as runtime-tested solely because its configuration is present.

## Author

Ramalingam Jayavelu  
Java Virtual Intern, Infosys Springboard
