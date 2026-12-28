# Jenkins CI/CD Integration and Provider Connection Debugging

**Project:** NeuroForge Nexus  
**Milestone:** M3 Infrastructure / M2 CI Pipeline Integration  
**Date:** 28 December 2026  
**Status:** Resolved and verified  
**Environment:** Windows 11, Docker Compose, Spring Boot, Angular, Jenkins, GitHub Actions, Keycloak

---

## 1. Objective

The objective was to establish a working Jenkins CI environment alongside the existing GitHub Actions integration and make Jenkins a functional execution provider within the NeuroForge Nexus CI/CD module.

The work involved two distinct stages:

1. Establishing and independently verifying Jenkins CI execution using the locally hosted Jenkins controller and a dedicated build agent.
2. Integrating that Jenkins instance into NeuroForge Nexus through provider registration and pipeline configuration, resolving the defects encountered during the process.

The intended final state was to have both Jenkins and GitHub Actions pipelines registered and executing successfully through NeuroForge Nexus.

## 2. Initial Jenkins Infrastructure Preparation

### 2.1 Existing infrastructure and architecture

The local development environment used the following architecture:

| Component | Configuration |
|---|---|
| Frontend | Angular 20 |
| Backend | Spring Boot 4.2 |
| Backend execution | Directly on Windows host |
| Frontend URL | `http://localhost:4200` |
| Backend URL | `http://localhost:8081` |
| Keycloak | `http://localhost:8082` |
| Jenkins controller | Docker container |
| Jenkins container | `nexus-jenkins` |
| Jenkins internal port | `8080` |
| Jenkins host port | `8085` |
| Jenkins browser URL | `http://localhost:8085` |
| Jenkins agent | `nexus-jenkins-agent` |
| Jenkins agent label | `neuroforge-m2` |

An important networking distinction was identified during setup.

The Spring Boot backend runs directly on the Windows host, whereas Jenkins runs inside Docker. Consequently, the backend must access Jenkins through the published host port:

`http://localhost:8085`

The Docker service hostname `jenkins:8080` would apply to containers communicating over the Docker Compose network, not to this standalone backend process.

### 2.2 Starting the local infrastructure

The local Docker Compose infrastructure was started using:

```powershell
cd C:\Users\Ramalingam\neuroforge-nexus

docker compose --profile "*" up -d

docker compose ps
```

The Jenkins container and its dedicated agent were checked after startup:

```powershell
docker logs --tail 40 nexus-jenkins-agent
```

The agent logs confirmed that the WebSocket connection was open and that the agent had connected to the Jenkins controller.

### 2.3 Verifying Jenkins port mapping

The published Jenkins port was verified rather than assumed:

```powershell
docker compose ps jenkins

docker port nexus-jenkins 8080/tcp
```

Expected mapping:

```text
0.0.0.0:8085
[::]:8085
```

This established that the Jenkins controller's internal port 8080 was accessible through host port 8085.

The Jenkins web interface was available at:

`http://localhost:8085`

The Jenkins controller was confirmed healthy.

## 3. Dedicated Jenkins Build Agent Configuration

A dedicated inbound Jenkins agent was configured for the NeuroForge M2 CI workload.

### 3.1 Agent configuration

| Property | Value |
|---|---|
| Node name | `neuroforge-m2-agent` |
| Node label | `neuroforge-m2` |
| Remote root directory | `/home/jenkins/agent` |
| Launch method | Inbound agent |
| Connection mode | WebSocket |
| Docker container | `nexus-jenkins-agent` |
| Docker image | `neuroforge-jenkins-agent:java25-maven-node22` |

The node name and label were intentionally different. The pipeline uses the label to select the appropriate execution agent.

### 3.2 Build environment

The custom agent image was prepared with the required build tools.

Verified environment:

| Tool | Version |
|---|---|
| Java | 25.0.5.1 |
| Maven | 3.9.9 |
| Node.js | 22.24.0 |
| npm | 10.9.9 |
| Git | 2.47.3 |

This provided a consistent execution environment for the backend and frontend build stages.

The Jenkins agent was confirmed online before proceeding.

## 4. Jenkinsfile Configuration in GitHub

The Jenkins pipeline definition was updated directly in GitHub Codespaces and committed to the `main` branch.

The change was made to the GitHub repository rather than by modifying the local M3 working branch.

### 4.1 Pipeline execution strategy

The Jenkinsfile was configured to:

- Run on the dedicated `neuroforge-m2` agent.
- Skip the default checkout and explicitly check out the repository.
- Disable concurrent builds, aborting an earlier build when a new one starts.
- Apply a 45-minute timeout.
- Accept a NeuroForge correlation UUID parameter.
- Accept a target environment parameter.
- Validate the installed Java, Maven, Node.js and npm environment.
- Execute backend tests and frontend builds in parallel.
- Publish backend test reports.
- Report the build result and supplied correlation UUID.

### 4.2 Pipeline stages

The pipeline contained the following stages:

1. **Checkout Repository**
   - Checks out the source repository.
   - Reports repository, branch and commit information.

2. **Validate Build Environment**
   - Checks Java and Maven.
   - Enforces Java 25.
   - Checks Node.js and npm.
   - Enforces Node.js 22.

3. **CI Jobs**
   - Runs backend tests and frontend build in parallel.

The backend command:

```bash
mvn -B -ntp -f backend/pom.xml test
```

The frontend commands:

```bash
npm ci
npm run build
```

The pipeline intentionally remained within the M2 CI scope. It did not introduce deployment, OCI publishing or additional quality-analysis stages.

### 4.3 Confirming the GitHub revision

The updated Jenkinsfile was retrieved from the remote `main` branch:

```powershell
git fetch origin main

git --no-pager show origin/main:Jenkinsfile

git log -1 --oneline origin/main
```

Verified remote commit:

```text
57abadb CI: Configure Jenkins pipeline for M2 builds on dedicated agent
```

This confirmed that Jenkins would use the updated Jenkinsfile from GitHub `main`.

## 5. Creating the Jenkins Job

The Jenkins job was configured using Pipeline script from SCM.

| Property | Value |
|---|---|
| Job name | `NeuroForge-M2-CI` |
| Definition | Pipeline script from SCM |
| SCM | Git |
| Repository | `https://github.com/lingarobotics/neuroforge-nexus.git` |
| Branch | `*/main` |
| Script path | `Jenkinsfile` |
| Lightweight checkout | Enabled |

The repository was configured as the source of truth for the Jenkins pipeline definition.

The job was created and executed directly through the Jenkins interface.

### 5.1 Independent Jenkins build verification

The Jenkins build executed successfully.

The backend test stage and frontend build stage completed. The frontend output included:

```text
Build at: 2026-12-28T10:37:45.074Z
Hash: 74f11d6ac296fbba
Time: 14594ms
```

The build's final output included:

```text
Build Number: 2
Correlation UUID:
Environment: DEVELOPMENT
Build Result: SUCCESS

NeuroForge Nexus CI completed successfully.

Finished: SUCCESS
```

The correlation UUID was empty because the job was executed directly from Jenkins without a NeuroForge-generated build attempt.

This independently established that the Jenkins infrastructure, agent, SCM checkout, backend test execution and frontend build were operational before integrating Jenkins into NeuroForge.

## 6. Integrating Jenkins into NeuroForge Nexus

With standalone Jenkins execution verified, the next step was to register Jenkins as a CI/CD execution provider inside NeuroForge Nexus.

The integration involved two operations:

1. Registering a Jenkins provider connection.
2. Configuring a Jenkins pipeline against the existing repository integration.

The first attempts exposed two separate application-level defects.

## 7. Issue One: Duplicate Provider Connection Registration

### 7.1 Observed behaviour

During provider registration, the application returned:

```text
HTTP 409 Conflict
```

The browser console reported:

```text
POST /api/v1/cicd/connections
```

The provider connection implementation was inspected using Codex.

The relevant backend implementation was:

`backend/src/main/java/com/neuroforge/nexus/cicd/service/ProviderConnectionService.java`

At line 90, the registration logic rejected duplicate connection names.

### 7.2 Root cause

The local database already contained an earlier Jenkins provider connection:

| Property | Existing connection |
|---|---|
| Name | `neuroforge-nexus-jenkins` |
| Provider | `JENKINS` |
| Base URL | `http://localhost:8080` |
| Status | `ACTIVE` |
| Health | `UNHEALTHY` |

The original URL was incorrect for the actual local architecture because the backend was running outside Docker and Jenkins was exposed through host port 8085.

A replacement connection was already present:

| Property | Replacement connection |
|---|---|
| Name | `neuroforge-nexus-jenkins-m2` |
| Provider | `JENKINS` |
| Base URL | `http://localhost:8085` |
| Status | `ACTIVE` |
| Health | `HEALTHY` |
| Last health check | HTTP 200 |

The duplicate-name validation was functioning as implemented. The problem was the assumption that a new registration was needed even though a replacement connection already existed.

### 7.3 Resolution

The existing healthy connection was retained and used.

No database reset, schema modification or destructive operation was necessary.

The correct provider connection for the integration was:

`neuroforge-nexus-jenkins-m2`

## 8. Issue Two: Jenkins Pipeline Creation Returned HTTP 400

### 8.1 Observed behaviour

After provider registration, pipeline creation still failed.

The browser reported:

```text
POST /api/v1/cicd/projects/2/pipelines
```

The backend returned:

```json
{
  "success": false,
  "message": "Jenkins pipelines require an active Jenkins provider connection",
  "error": {
    "code": "BAD_REQUEST",
    "details": []
  }
}
```

### 8.2 Frontend request flow investigation

The frontend request flow was traced through the following files:

| Component | Responsibility |
|---|---|
| `cicd-dashboard.component.ts` | Pipeline form and submission |
| `cicd-api.service.ts` | CI/CD API operations |
| `api-client.service.ts` | Shared API client |
| `jwt.interceptor.ts` | Authentication token handling |
| `keycloak.service.ts` | Keycloak authentication integration |

The dashboard's `createPipeline()` method invoked the CI/CD API service.

The pipeline request model already supported:

```typescript
providerConnectionId?: number | null;
```

However, the actual form submission did not populate the Jenkins provider connection ID.

### 8.3 Backend validation and root cause

The relevant backend implementation was:

`backend/src/main/java/com/neuroforge/nexus/cicd/service/PipelineService.java`

At line 244, the service produced the exact error message when the Jenkins connection ID was missing.

The validation required:

- A provider connection ID.
- A Jenkins provider connection.
- An active connection status.

The service also performed project access and repository ownership checks.

The investigation established that provider connections were global in the existing schema.

**Confirmed root cause:** The frontend selected the Jenkins execution provider but submitted a null `providerConnectionId`.

Selecting `JENKINS` alone did not identify which registered Jenkins connection should execute the pipeline.

This was a frontend-to-backend contract issue, not a Jenkins controller or build-agent failure.

## 9. Codex-Assisted Diagnosis and Implementation

The repository was investigated using Codex after the initial manual inspection.

The investigation began with PowerShell because `rg` (ripgrep) was not available in the local PowerShell environment.

The initial search command:

```powershell
rg -n -C 8 "api/v1/cicd/projects|createPipeline|keycloak.service" frontend/src
```

returned:

```text
rg : The term 'rg' is not recognized as the name of a cmdlet,
function, script file, or operable program.
```

The search was then performed using built-in PowerShell functionality:

```powershell
Get-ChildItem .\frontend\src -Recurse -File -Include *.ts,*.html |
    Select-String -Pattern 'api/v1/cicd/projects|createPipeline|keycloak.service' -Context 8,8
```

The exact Keycloak service location was identified:

```text
frontend/src/app/core/auth/keycloak.service.ts
```

The investigation established that Keycloak was part of the shared authentication and API request infrastructure, but the specific HTTP 400 response was produced by Jenkins provider-connection validation in the backend.

The Keycloak username synchronization warning was a separate issue.

### 9.1 Implemented frontend changes

Codex updated:

`frontend/src/app/features/cicd/cicd-dashboard/cicd-dashboard.component.ts`

The dashboard was updated to:

- Load active Jenkins provider connections.
- Allow the user to select the intended connection.
- Display the connection URL and health information.
- Submit the selected provider connection ID.
- Improve duplicate-name guidance.

The dashboard template was also updated:

`frontend/src/app/features/cicd/cicd-dashboard/cicd-dashboard.component.html`

This made provider connection selection an explicit part of Jenkins pipeline configuration.

### 9.2 Regression tests

Frontend regression coverage was added to:

`frontend/src/app/features/cicd/cicd-dashboard/cicd-dashboard.component.spec.ts`

A backend connection validation test was added to:

`backend/src/test/java/com/neuroforge/nexus/cicd/CicdWorkflowIntegrationTest.java`

These changes addressed the missing provider connection selection and helped prevent recurrence of the request-payload defect.

## 10. Human Review of Codex Changes

Codex's proposed changes were not accepted solely on the basis of its summary.

The changes were inspected through the VS Code interface using **View Changes**.

This provided a human review of the actual modified files and their diffs.

The review process was intended to verify:

- The affected frontend component and template.
- The selected provider connection handling.
- The submitted pipeline request.
- The added regression tests.
- Whether the changes introduced unrelated modifications.

The implementation was then verified through the available frontend and backend tests.

## 11. Automated Verification

Codex reported the following verification results:

| Verification | Result |
|---|---|
| Dashboard component tests | 22 passed |
| JWT/API client tests | 5 passed |
| Backend workflow tests | 2 passed |
| Security and username worker tests | 7 passed |
| Angular production build | Successful |
| `git diff --check` | No errors |

The Angular build was executed using:

```powershell
npm.cmd run build
```

The diff whitespace/error check was:

```powershell
git diff --check
```

These results established that the focused frontend and backend changes passed the reported automated checks.

At this stage, Codex had not yet verified pipeline creation through an authenticated live UI session. That remaining verification was performed manually after restarting the application.

## 12. Restarting and Verifying the Updated Application

After the implementation and automated checks, the Spring Boot backend and Angular frontend were restarted so that the updated code could be tested through the running application.

The existing healthy Jenkins provider connection was retained.

No new provider registration was required.

The application was then opened through the browser, and the CI/CD dashboard was navigated to Project 2.

The Jenkins pipeline was configured using the existing healthy provider connection.

### 12.1 Final pipeline configuration

| Field | Value |
|---|---|
| Repository | `lingarobotics/neuroforge-nexus` |
| Project ID | `2` |
| Pipeline name | `NeuroForge Nexus jenkins` |
| Execution provider | `JENKINS` |
| Provider connection | `neuroforge-nexus-jenkins-m2` |
| Jenkins job path | `NeuroForge-M2-CI` |
| Branch | `main` |
| Quality gate policy | `BLOCK_ON_FAIL` |

The provider connection was explicitly selected in the UI.

This allowed the updated frontend to submit the correct provider connection ID to the backend.

The pipeline was successfully registered and its execution completed.

## 13. Final Verification: Both CI/CD Providers Succeeded

The final NeuroForge Nexus CI/CD dashboard displayed two successful pipelines.

| Pipeline | Provider | Branch | Status | Triggered By |
|---|---|---|---|---|
| NeuroForge Nexus jenkins | JENKINS | main | SUCCEEDED | ADMIN |
| NeuroForge Nexus | GITHUB_ACTIONS | main | SUCCEEDED | ADMIN |

This confirmed that:

1. The Jenkins provider connection was usable by NeuroForge.
2. The Jenkins pipeline could be registered through the NeuroForge UI.
3. The pipeline could execute successfully through the Jenkins integration.
4. The existing GitHub Actions pipeline continued to execute successfully.
5. Both execution providers were operational in the same NeuroForge Nexus CI/CD module.

The final screenshot provides the application-level evidence of both successful pipeline executions.

## 14. Evidence and Screenshots

All screenshots are stored under:

`docs/debugging/images/`

### 14.1 Jenkins build success after the Codex-assisted investigation

This screenshot captures the Jenkins build succeeding after the provider and pipeline configuration issues were investigated and resolved.

![Jenkins build success after Codex-assisted debugging](images/jenkins-build-show-success-after-clearing-issue-with-codex-leveraging-after-finding-initially-using-powershell.png)

### 14.2 Human review of Codex changes in VS Code

This screenshot captures the human review process using the VS Code **View Changes** interface.

It shows the Codex conversation alongside the code changes in the editor, documenting that the implementation was inspected rather than accepted solely from the generated summary.

![Human review of Codex changes in VS Code](images/jenkins-success-related-screenshot-shows-I-as-human-reviewed-the-code-changes-in-vscode-ui-by-clicking-'view-changes'-as-a-practice-shown-both-codex-chat-ui-and-changes-in-code-editor.png)

### 14.3 Final NeuroForge CI/CD pipeline status

This screenshot documents the two successful pipeline entries:

- Jenkins pipeline execution through NeuroForge Nexus.
- Existing GitHub Actions pipeline execution.

![Jenkins and GitHub Actions successful pipeline statuses](images/jenkins-build-status-of-two-one-initiated-and-succeeded-via-neuroforge-nexus-admin-another-is-test-build-done-in-locahost-of-jenkins-itself.png)

## 15. Keycloak Warning: Separate Investigation

During the investigation, the backend also reported a Keycloak username synchronization warning.

The relevant implementation was:

`backend/src/main/java/com/neuroforge/nexus/service/IdentityUsernameSyncWorker.java`

The worker attempted to update the Keycloak username attribute, which Keycloak rejected with:

```text
error-user-attribute-read-only
```

This was determined to be independent of the Jenkins provider registration and pipeline creation failures.

It did not explain:

- The duplicate provider registration HTTP 409.
- The missing provider connection ID.
- The Jenkins pipeline creation HTTP 400.

The warning remains a separate identity synchronization concern and should be investigated independently.

No unrelated Keycloak changes were required to resolve the CI/CD integration.

## 16. Final Outcome

The Jenkins CI/CD integration was successfully established and verified through NeuroForge Nexus.

The work progressed from local Jenkins infrastructure preparation to independent Jenkins execution, followed by application-level provider registration, pipeline configuration, debugging, regression testing and final live UI verification.

### Final state

| Area | Result |
|---|---|
| Jenkins controller | Healthy |
| Dedicated Jenkins agent | Online |
| Jenkins Java/Maven/Node environment | Verified |
| GitHub `main` Jenkinsfile | Updated and verified |
| Standalone Jenkins CI build | SUCCESS |
| Jenkins provider connection | ACTIVE / HEALTHY |
| Jenkins pipeline registration | Successful |
| Jenkins pipeline execution | SUCCEEDED |
| GitHub Actions pipeline | SUCCEEDED |
| Frontend regression tests | Passed |
| Backend regression tests | Passed |
| Angular production build | Passed |
| Diff validation | Passed |

### Engineering observations

1. Network addresses must be evaluated from the actual execution environment. A Docker service hostname is not interchangeable with a host-published port when the backend runs outside Docker.
2. Provider selection and provider connection selection are separate concerns. A pipeline must identify the actual registered connection, not merely the provider type.
3. Frontend and backend contracts must be verified together. A nullable request field can cause a backend validation failure even when the UI appears to have a provider selected.
4. Existing provider records should be inspected before attempting duplicate registration.
5. Automated tests are necessary, but final integration verification must also exercise the authenticated application workflow.
6. AI-assisted changes should be reviewed against the actual diff. The generated summary is not a substitute for human inspection.

### Change-management record

The Codex-assisted investigation and implementation were performed without:

- Git commits.
- Git pushes.
- Database resets.
- Database migrations.
- Destructive database operations.
- Unapproved branch changes.

The existing M3 working state was preserved.

---

**Conclusion:** NeuroForge Nexus now has two successfully verified CI/CD execution paths: Jenkins and GitHub Actions. The Jenkins integration was achieved without replacing the existing GitHub Actions workflow, and the final dashboard confirms that both providers can execute successfully through the application.