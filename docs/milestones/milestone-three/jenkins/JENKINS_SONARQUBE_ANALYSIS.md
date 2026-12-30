# Standalone Jenkins SonarQube Analysis

This guide documents the separate Jenkins SonarQube analysis job and its archived evidence handoff to NeuroForge.

It does not describe the general `Jenkinsfile` scanner stage. The standalone analysis job has its own execution and evidence-retrieval flow.

See the [Jenkins Integration Guide](JENKINS_INTEGRATION.md), [SonarQube Integration](../sonarqube/SONARQUBE_INTEGRATION.md), and [SonarQube Analysis Reports](../sonarqube/SONARQUBE_ANALYSIS_REPORTS.md).

## 1. Archived Analysis Evidence

After the `NeuroForge-Code-Analysis` Jenkins job succeeds, NeuroForge retrieves its archived analysis evidence through `EvidenceReconciler`.

Source: [`EvidenceReconciler.java`](../../../../backend/src/main/java/com/neuroforge/nexus/cicd/service/EvidenceReconciler.java)

The retrieval process:

1. Verifies the Jenkins queue and executable build numbers.
2. Requests the archived artifact at `artifact/backend/sonar.json` from the corresponding Jenkins build.
3. Processes the retrieved evidence.

The Jenkins job must archive `artifact/backend/sonar.json` before reporting success. A successful Jenkins build without this required artifact does not satisfy the evidence handoff contract.

[`JenkinsEvidenceTest`](../../../../backend/src/test/java/com/neuroforge/nexus/cicd/integration/jenkins/JenkinsEvidenceTest.java) covers the artifact retrieval behavior.

### 1.1 Retrieval failures

The following retrieval outcomes fail the evidence operation with an error code in the form `JENKINS_ARTIFACT_HTTP_<status>`:

| Retrieval outcome | HTTP status | Behavior |
|---|---:|---|
| Archived artifact is missing | 404 | Fails the evidence operation. |
| Access is denied | 401 or 403 | Fails the evidence operation. |
| Request is redirected | Redirect response | Fails the evidence operation. |

Rate-limit responses and server errors remain retryable until the evidence deadline.

Once the deadline has expired, the first subsequent poll records the timeout before attempting artifact retrieval. The timeout therefore takes precedence over another retrieval attempt after expiry.

## 2. SonarQube Address Mapping

The Jenkins agent and NeuroForge backend may use different network addresses to reach the same SonarQube instance.

When this occurs, configure:

`cicd.sonar-accounts.<connection-id>.jenkins-scanner-url`

only after verifying that both addresses resolve to the intended SonarQube instance.

### 2.1 Connection 8 mapping

For connection `8`, the configured address mapping is:

| Execution context | SonarQube URL |
|---|---|
| Jenkins agent | `http://nexus-sonarqube:9000` |
| Windows host | `http://localhost:9000` |

The Jenkins scanner URL is an alternate address for the same SonarQube instance. It must not be treated as a replacement for the provider connection's configured base URL.

### 2.2 Scope of the alternate URL

This alternate address applies only to the standalone Jenkins analysis job when used with the configured connection, base URL, and SonarQube project key.

Compute Engine task-status and quality-gate requests continue to use the approved SonarQube provider connection.

The alternate scanner URL therefore changes where the standalone Jenkins job reaches SonarQube. It does not redirect the backend's provider API operations.

## 3. Evidence Boundary

The archived `sonar.json` file is the evidence artifact produced by the standalone Jenkins analysis job.

It must not be treated as interchangeable with:

- A SonarQube current-project report.
- An exact historical snapshot of all source files or analysis data.
- A guarantee that every SonarQube report section is available through the provider API.

The distinction matters because archived job evidence and SonarQube report APIs have different data sources, scopes, and availability constraints.

See [SonarQube Analysis Reports](../sonarqube/SONARQUBE_ANALYSIS_REPORTS.md) for:

- Report section semantics.
- Pagination behavior.
- Current-project versus analysis-scoped data.
- Provider permission limitations.

