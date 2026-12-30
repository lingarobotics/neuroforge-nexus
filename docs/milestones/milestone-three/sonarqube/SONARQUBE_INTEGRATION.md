# SonarQube Server Integration

This guide documents the SonarQube Server connection, project association, analysis-task tracking, and quality-gate behavior implemented in M3.

SonarQube Cloud is outside the stated M3 scope.

The shared [M3 Integrations and REST API Reference](../M3_INTEGRATIONS_AND_API.md) remains authoritative for API paths, access codes, and request contracts. See also [Security and Setup](../M3_SECURITY_AND_SETUP.md), [SonarQube Completed Analysis Reports](SONARQUBE_ANALYSIS_REPORTS.md), and [Standalone Jenkins SonarQube Analysis](../jenkins/JENKINS_SONARQUBE_ANALYSIS.md).

## 1. Responsibility and Execution Boundaries

The integration has three distinct responsibilities:

| Component | Responsibility |
|---|---|
| SonarQube Server | Performs code analysis and provides analysis, Compute Engine, quality-gate, and project data. |
| GitHub Actions or Jenkins | Executes the scanner as part of a CI workflow. |
| NeuroForge Nexus | Manages the SonarQube connection, project association, analysis tracking, and quality evidence. |

A scanner invocation alone does not establish that an analysis completed successfully or that its quality gate passed.

The following are separate lifecycle outcomes:

1. Scanner execution was initiated.
2. SonarQube accepted and processed the analysis task.
3. The Compute Engine task completed and supplied an analysis ID.
4. The analysis-specific quality gate was retrieved and interpreted.

Each outcome requires its own evidence. Do not infer a later outcome from an earlier one.

## 2. Authentication and Permissions

### 2.1 Web API authentication

`SonarQubeApiClient` authenticates using the active connection's decrypted User Token.

Source: [`SonarQubeApiClient.java`](../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/sonarqube/SonarQubeApiClient.java)

The client uses HTTP Basic authentication with:

- Username: the User Token.
- Password: an empty string.

A supplied candidate credential is used only during a credential probe. Normal provider requests use the encrypted credential stored in the active connection.

Scanner execution uses a separate CI credential. The Nexus Web API credential and scanner credential must not be treated as interchangeable.

### 2.2 Connection 8 validation requirements

For connection `8`, credential replacement and health validation require all of the following:

1. `/api/authentication/validate` returns `valid=true`.
2. `/api/users/current` identifies the login as `neuroforge-integration`.
3. `/api/components/show` returns a matching project with `qualifier=TRK` for every active project key, including `neuroforge-nexus`.

The pre-registration authentication check alone does not certify that the account can access every active project.

### 2.3 SonarQube Server 26.12 endpoint permissions

The following table documents the required permissions for the integration's relevant provider operations.

| SonarQube endpoint | Permission and purpose |
|---|---|
| `/api/components/show?component=...` | Project Browse, used to validate project identity. |
| `/api/measures/component?component=...` | Project Browse or Execute Analysis for current measures. These measures describe the project and may reflect another run. |
| `/api/ce/task?id=...` | Project-scoped Execute Analysis is sufficient for the task. Global Execute Analysis or applicable administration also qualifies. Project Browse alone is insufficient. |
| `/api/qualitygates/project_status?analysisId=...` | Project Browse or Execute Analysis is sufficient for an exact analysis quality gate. |
| `/api/projects/search` | Administer System for administrative discovery. Ordinary integration should use a known project key. |
| `/api/permissions/groups` and `/api/ce/activity` | System administration or project administration for an appropriately scoped query. Neither endpoint participates in credential validation or connection health. |

Keep administrative permissions restricted. Routine project reads do not require a SonarQube administrator grant.

### 2.4 Provider and Nexus authorization failures

Upstream SonarQube HTTP 401 and 403 responses are translated into HTTP 502 responses with a SonarQube authentication or authorization message.

Nexus authorization is evaluated separately. A user who has valid Nexus project access does not automatically gain SonarQube provider permissions.

Connection health records failures in the connection DTO. Upstream response bodies are excluded from the resulting health messages.

## 3. Credential Separation and Rotation

### 3.1 Credential ownership

Two credentials serve different purposes:

| Purpose | Credential | Storage and use |
|---|---|---|
| Scanner execution | `SONAR_TOKEN` (Global Analysis Token) | Jenkins credential `sonarqube-token`, used by `Jenkinsfile.analysis`, and scanner secrets configured in GitHub Actions. |
| Nexus Web API | `SONAR_API_TOKEN` (User Token for `neuroforge-integration`) | Protected input to an administrator's credential-rotation request for connection `8`. Subsequent Nexus provider requests use the connection's encrypted credential. |

Nexus does not read `SONAR_API_TOKEN` as a runtime override. Changing a local environment variable alone does not update the credential stored in the database.

Keep the existing encryption key and webhook secret during credential rotation.

### 3.2 Connection-specific configuration

The `cicd.sonar-accounts` configuration entry for connection ID `8` pins the local server, account, and project described in this guide.

Review this non-secret mapping when deploying to another installation, because database connection IDs may differ between environments.

Connections without a configured account policy still perform the following checks during health validation and credential replacement:

- Authentication validation.
- Nonempty authenticated login.
- Access to every active project.

### 3.3 Rotate and verify connection 8

The following procedure applies to the configured local connection.

**Preconditions**

- The updated backend is running.
- The operator is signed in as a Nexus administrator.
- A trusted client is used with request logging and history disabled.
- HTTPS is used outside isolated loopback development.
- The protected `SONAR_API_TOKEN` value is available in memory for the rotation request.

**Procedure**

1. **Verify the existing connection and associations.**

   Request:

   `GET /api/v1/cicd/connections?providerType=SONARQUBE`

   Confirm that connection `8` is active, approved, and targets:

   `http://localhost:9000`

   Also confirm the expected integration records:

   - Active association `1` for `neuroforge-nexus`.
   - Nexus project ID `2`.
   - Approved pipeline ID `5`.

   Stop if the connection identity, authorization, or destination is uncertain.

2. **Submit the credential rotation.**

   Request:

   `POST /api/v1/cicd/connections/8/rotate-secret`

   Populate the JSON field `secretCredential` in memory from the protected `SONAR_API_TOKEN` value.

   Omit `webhookSecret`.

   Never place credentials in URLs, command arguments, transcripts, or troubleshooting output.

   The server validates the candidate credential before saving it. If validation fails, both encrypted credential values remain unchanged.

3. **Verify the rotation result.**

   Require HTTP 200 and confirm:

   - `data.id` is `8`.
   - `data.status` is `ACTIVE`.
   - `data.credentialRotatedAt` contains the new rotation timestamp.

   Credential rotation clears stale health information.

   Then request:

   `POST /api/v1/cicd/connections/8/health-check`

   Require:

   `data.lastHealthStatus = HEALTHY`

   HTTP 200 alone confirms only that the health-check request completed. It does not establish that the connection is healthy.

4. **Verify stored-credential access.**

   Request:

   `GET /api/v1/code-analysis/projects/2/associations/1/measures`

   using an account with the required project access.

   Verify the component key and recheck association `1` and pipeline `5`.

   The health check and measures request exercise the credential stored by Nexus. A direct SonarQube request from a local shell cannot establish which credential Nexus is using.

5. **Verify existing analysis evidence when available.**

   For an existing correlated report, check the corresponding Compute Engine task, analysis ID, and quality gate according to the [analysis lifecycle](#4-project-association-and-analysis-lifecycle).

   If no corresponding analysis exists in Nexus, leave this live verification unverified.

   Do not create artificial evidence or trigger a build merely to validate credential rotation.

### 3.4 Rotation failure and rollback

If validation fails, inspect the configured account and the [endpoint permission requirements](#2-authentication-and-permissions).

For a later rollback, repeat the same validated rotation procedure using a retained, authorized User Token for the configured account.

Keep the scanner credential in CI. Do not replace it with the Nexus Web API credential.

## 4. Project Association and Analysis Lifecycle

The shared [REST route inventory](../M3_INTEGRATIONS_AND_API.md#quality-and-container-images) documents project discovery, association, analysis recording, and refresh endpoints.

Project associations and analysis records are project-scoped. Their request fields and required JSON values are documented in the [shared request contracts](../M3_INTEGRATIONS_AND_API.md#json-request-fields).

### 4.1 Analysis task tracking

`SonarQubeService` validates the evidence server, Compute Engine task ID, and project key when polling an analysis task.

Source: [`SonarQubeService.java`](../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/sonarqube/SonarQubeService.java)

The task lifecycle has the following behavior:

- Pending and in-progress tasks remain pending.
- A successful task must provide a nonempty analysis ID.
- The returned analysis ID must be consistent with any analysis ID already recorded.
- The validated analysis ID is used to retrieve the corresponding quality gate.
- A failed or canceled task records failure.

The Compute Engine task ID and analysis ID are different identifiers:

- **CE task ID:** Identifies the submitted SonarQube processing task.
- **Analysis ID:** Identifies the completed analysis and selects its analysis-specific quality gate.

### 4.2 Quality-gate interpretation

The analysis-specific quality-gate status is mapped as follows:

| SonarQube gate status | NeuroForge interpretation |
|---|---|
| `OK` | Passed |
| `ERROR` | Failed |
| Other values | Unknown |

A project-wide quality-gate result cannot establish the result for a particular analysis. The analysis ID must be used when retrieving the exact gate.

### 4.3 Task submission boundary

The implementation accepts a supplied Compute Engine task ID for analysis tracking.

However, the [Verification and Traceability Matrix](../M3_VERIFICATION_AND_TRACEABILITY.md) records that the checked-in provider workflow definitions do not submit the CE task ID to Nexus.

This is an important integration boundary: scanner execution and task acceptance by SonarQube do not automatically establish that NeuroForge received and persisted the task identifier.

Do not infer successful analysis tracking merely because a scanner command started or completed.

## 5. Measures, Quality Policy, and Report Semantics

### 5.1 Current project measures

The API's current project measures may describe a different analysis from the one associated with a particular build run.

Current component measures must therefore be interpreted separately from the analysis-specific quality-gate result.

### 5.2 Completed analysis reports

The [SonarQube Completed Analysis Reports Guide](SONARQUBE_ANALYSIS_REPORTS.md) documents the distinction between:

- Exact-analysis quality-gate data.
- Current project issues.
- Current per-file measures.
- Source-line coverage evidence.
- Current security hotspots.
- Retained project history.

Provider permissions and data retention can limit individual report sections.

A completed-run report is retrieved on demand and is not a complete historical snapshot of all project data at analysis time.

### 5.3 Quality policy and build outcome

Quality-gate outcome remains separate from build outcome.

A project pipeline can use one of the following quality policies:

| Policy | Intended behavior |
|---|---|
| `DISABLED` | Quality-gate enforcement is disabled. |
| `WARN_ONLY` | A gate failure is treated as a warning rather than a blocking condition. |
| `BLOCK_ON_FAIL` | A failed quality gate blocks according to the configured policy. |
| `BLOCK_ON_FAIL_OR_ERROR` | A failed or error gate blocks according to the configured policy. |

Inspect the configured policy and persisted analysis evidence before interpreting the pipeline outcome. Do not infer a quality-gate result from the build status alone.

The [M3 Implementation Overview](../M3_IMPLEMENTATION_OVERVIEW.md#analysis-and-image-evidence) documents the implemented gate behavior and its current limitations.

## 6. Related References

| Reference | Responsibility |
|---|---|
| [M3 Integrations and REST API](../M3_INTEGRATIONS_AND_API.md) | Shared endpoint inventory, access codes, and request contracts. |
| [Security and Setup](../M3_SECURITY_AND_SETUP.md) | Credential encryption, connection security, and webhook configuration. |
| [SonarQube Completed Analysis Reports](SONARQUBE_ANALYSIS_REPORTS.md) | Report sections, data scope, pagination, and provider limitations. |
| [Jenkins Integration](../jenkins/JENKINS_INTEGRATION.md) | Jenkins connection and execution tracking. |
| [Standalone Jenkins SonarQube Analysis](../jenkins/JENKINS_SONARQUBE_ANALYSIS.md) | Archived analysis evidence and scanner URL mapping. |
| [M3 Verification and Traceability](../M3_VERIFICATION_AND_TRACEABILITY.md) | Observed integration outcomes and verification boundaries. |