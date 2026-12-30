# SonarQube Completed Analysis Reports

This guide documents the completed-run report view, its upstream SonarQube queries, and the data scope represented by each report section.

It complements the [SonarQube Integration Guide](SONARQUBE_INTEGRATION.md) and the shared [M3 Integrations and REST API Reference](../M3_INTEGRATIONS_AND_API.md).

Reports are retrieved on demand. They are not stored snapshots of all project data as it existed when the analysis completed. Each section must therefore be interpreted according to its upstream data source and scope.

## 1. Access and Request Flow

### 1.1 Opening a completed analysis report

Navigate to:

**Code Analysis → Independent runs → View report**

The completed-run report header identifies the execution context:

- Branch.
- Commit.
- Build attempt.
- SonarQube Compute Engine (CE) task.
- SonarQube analysis ID.
- Analysis completion time.

The separate **Current project measures** view continues to retrieve the current component summary. It is not an analysis-specific historical report.

### 1.2 Backend endpoint and validation

`CodeAnalysisController` exposes the completed-run report endpoint:

`GET /api/v1/code-analysis/projects/{projectId}/runs/{runId}/report/{section}`

Source: [`CodeAnalysisController.java`](../../../../backend/src/main/java/com/neuroforge/nexus/cicd/api/CodeAnalysisController.java)

The endpoint requires project access. Before retrieving report data, NeuroForge validates the relevant execution and integration context, including:

- The completed analysis run.
- The authenticated analysis.
- The repository.
- The active SonarQube association.
- The SonarQube server.
- The required identifiers.

Provider requests use the approved SonarQube connection.

The browser does not supply the analysis ID or SonarQube credentials. NeuroForge resolves and validates the required context on the backend.

Report retrieval is read-only with respect to stored analysis results. It does not modify or replace the persisted run or analysis records.

## 2. Report Sections and Data Scope

Each report section uses a different SonarQube API request. The distinction between analysis-scoped and current-project data is important when interpreting a completed run.

| Section | SonarQube request | Data scope and meaning |
|---|---|---|
| `GATE` | `/api/qualitygates/project_status?analysisId=…` | Exact analysis verdict, including conditions, measured values, comparators, and thresholds. |
| `ISSUES` | `/api/issues/search?components=…&resolved=false` | Current unresolved project findings, including severity, type, rule, message, and available locations. |
| `FILES` | `/api/measures/component_tree?component=…&qualifiers=FIL&metricKeys=…` | Current per-file measures, including coverage, uncovered and coverable line counts, duplication density, lines, and blocks. |
| `LINES` | `/api/sources/lines?key=…&from=…&to=…` | Current zero-hit and duplicated line numbers for a file verified against the selected project page. Requires source access. Code and SCM metadata are omitted from the Nexus response. |
| `HOTSPOTS` | `/api/hotspots/search?project=…` | Current security hotspots, including category, probability, review status, and available resolution. |
| `HISTORY` | `/api/measures/search_history?component=…&metrics=…` | Retained project measure trends aligned by SonarQube timestamp. Missing values remain absent. |

### 2.1 Analysis-scoped versus current-project data

The `GATE` section is requested using the completed analysis ID. Its quality-gate verdict and conditions therefore correspond to that specific analysis.

The other sections query project-level data without the completed analysis ID. Their results represent the project state available when the report is requested.

Consequently:

- Current unresolved issues may differ from those present when the analysis completed.
- File measures may reflect a later analysis.
- Source-line results may reflect the current source state.
- Hotspot review states may have changed.
- History depends on the measures and timestamps retained by SonarQube.

A completed-run report is therefore a combination of analysis-specific and current-project information, not a fully historical reproduction of the original analysis.

## 3. Response and Pagination

The report response contains:

| Field | Meaning |
|---|---|
| `rows` | Items returned for the requested section and page. |
| `total` | Total count when provided by the section's upstream query. |
| `more` | Indicates whether additional paginated results are available. |
| `gateStatus` | Optional quality-gate status when applicable. |

Project report sections use a one-based `page` parameter with 25 items per page.

### 3.1 Source-line pagination

The `LINES` section uses a separate pagination contract.

The request supplies:

- The original file page.
- A URL-encoded file key in the `file` parameter.
- A one-based `linePage` parameter.

Each line page covers 200 source lines.

Line-window pagination does not provide a total count. The client must not interpret the absence of a total as evidence that no additional source lines exist.

The file key is checked against the selected project page before source-line retrieval. The response includes the relevant line findings but omits source code and SCM metadata.

## 4. Limitations and Interpretation

### 4.1 Provider permissions and retention

Individual report sections depend on SonarQube API permissions and the availability of retained provider data.

A section may therefore be unavailable or incomplete even when the completed analysis and its quality-gate result are accessible.

See [SonarQube Authentication and Endpoint Permissions](SONARQUBE_INTEGRATION.md#authentication-and-permissions).

### 4.2 Current data is not historical evidence

Project-level sections may change after a completed run.

The report does not reconstruct historical issue states, file contents, source-line findings, or hotspot states from the analysis completion time.

In particular:

- A current project measure is not proof of the measure recorded for a specific `BuildAttempt`.
- Current unresolved issues are not a historical issue snapshot.
- Current source-line results are not an exact historical source snapshot.
- A historical quality-gate verdict does not make the other current-project sections historical.

### 4.3 Interpreting unexpected zero coverage

An unexpected 0% coverage result requires investigation of the analysis pipeline.

Inspect the corresponding Jenkins log for:

1. JaCoCo execution-data generation.
2. JaCoCo XML report generation.
3. SonarQube scanner configuration and report import.

Zero recorded coverage hits alone cannot distinguish between a missing or unimported coverage report and code that was executed without being covered by tests.

The report should therefore not be used to conclude that coverage instrumentation or report import succeeded merely because a coverage measure is present.

## 5. Related References

| Reference | Responsibility |
|---|---|
| [SonarQube Integration](SONARQUBE_INTEGRATION.md) | Provider connection, authentication, permissions, and API access. |
| [Jenkins Integration](../jenkins/JENKINS_INTEGRATION.md) | Jenkins connection and execution tracking. |
| [Standalone Jenkins SonarQube Analysis](../jenkins/JENKINS_SONARQUBE_ANALYSIS.md) | Archived `sonar.json` evidence handoff and scanner URL mapping. |
| [M3 Integrations and REST API](../M3_INTEGRATIONS_AND_API.md) | Shared M3 endpoint inventory and request contracts. |