# Jenkins Integration

This guide documents the Jenkins connection, job discovery, build dispatch, and execution tracking implemented in M3.

The shared [REST route inventory and request contracts](../M3_INTEGRATIONS_AND_API.md) remain authoritative for API paths, access codes, and JSON fields. See also [Security and Setup](../M3_SECURITY_AND_SETUP.md), the [Jenkins Pipeline Reference](JENKINS_PIPELINE_REFERENCE.md), and the [Standalone Jenkins SonarQube Analysis Guide](JENKINS_SONARQUBE_ANALYSIS.md).

## 1. Scope and Connection

Jenkins is a CI/CD execution provider. It has a separate responsibility from:

- **GitHub Actions:** An alternative CI/CD execution provider.
- **SonarQube:** A code-quality analysis service.
- **Container registry:** A service that stores and distributes container images.

These integrations are not interchangeable. A configured Jenkins connection does not establish that a particular job supports every downstream operation.

### 1.1 Authentication and outbound access

Authenticated Jenkins connections use the registered username and API token with HTTP Basic authentication.

Public hosts and administrator-approved private hosts are subject to the shared outbound connection and host-validation rules documented in [Security and Setup](../M3_SECURITY_AND_SETUP.md).

### 1.2 Job discovery

`JenkinsApiClient` retrieves top-level jobs and one nested job list.

Source: [`JenkinsApiClient.java`](../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/jenkins/JenkinsApiClient.java)

The client flattens the returned job information, but this does not provide arbitrary-depth folder traversal. Jobs nested beyond the returned levels are not necessarily discovered.

Parameter definitions are retrieved separately using the supplied `jobPath`.

### 1.3 Discovery API and authorization

The [REST API inventory](../M3_INTEGRATIONS_AND_API.md#connections-installations-and-repositories) documents the Jenkins job and parameter discovery endpoints.

Both controller methods use the main JWT security chain and do not perform a mapped employee lookup themselves. Their availability therefore depends on authenticated access and usable Jenkins provider configuration.

The Jenkins connection requirement for pipeline creation is documented in the [shared request contracts](../M3_INTEGRATIONS_AND_API.md#json-request-fields).

## 2. Build Dispatch and Correlation

The execution service injects `NEUROFORGE_CORRELATION_UUID` into the Jenkins parameter map and dispatches the configured job through Jenkins' `buildWithParameters` endpoint.

The correlation UUID connects the Jenkins execution request to the corresponding NeuroForge `BuildAttempt`.

### 2.1 Branch selection

NeuroForge does not automatically translate the pipeline's configured branch into a Jenkins SCM branch selection.

The Jenkins job must implement any required branch mapping through its own parameters or pipeline logic. A configured NeuroForge branch alone does not guarantee that Jenkins checks out or builds that branch.

### 2.2 Queue and build tracking

The client extracts the queue item ID from the `Location` header returned by Jenkins after dispatch.

Execution tracking then follows this sequence:

1. Submit the parameterized build request.
2. Extract the Jenkins queue item ID.
3. Poll `/queue/item/{id}/api/json`.
4. Wait until Jenkins exposes an executable build number.
5. Query the corresponding Jenkins build.

A cancelled queue item terminates the attempt.

The queue item ID and executable build number are distinct identifiers:

- **Queue ID:** Identifies the submitted item while it is waiting in the Jenkins queue.
- **Build number:** Identifies the executable Jenkins job build after an executor is assigned.

If the queue ID is unavailable, queue polling cannot identify the submitted item. If the executable build number is unavailable, the corresponding build-detail polling path cannot identify the execution.

## 3. Jenkins Result Mapping

The execution service maps Jenkins build results to NeuroForge attempt states as follows:

| Jenkins result | NeuroForge attempt state |
|---|---|
| `SUCCESS` | `SUCCEEDED` |
| `ABORTED` | `CANCELLED` |
| `FAILURE` or `UNSTABLE` | `FAILED` |
| Building or null result | `IN_PROGRESS` |
| Unknown result | `OUTCOME_UNKNOWN` |

A dispatch response indicates that Jenkins accepted the build request, not that the build completed successfully.

The shared [Pipeline, Build, and Dashboard API Reference](../M3_INTEGRATIONS_AND_API.md#pipelines-builds-and-dashboard) documents the trigger, cancellation, rerun, reconciliation, and recovery routes. In particular, an HTTP 201 response from a dispatch operation does not establish a successful terminal attempt state.

## 4. Webhook and Recovery Boundaries

Jenkins webhook authentication and event deduplication are documented in [Security and Setup](../M3_SECURITY_AND_SETUP.md#webhook-authentication-and-replay).

A valid webhook and an API-polled build result are separate evidence inputs. Neither should be interpreted as proof that every remote Jenkins job identity, configuration, or execution capability has been independently verified.

The [Verification and Traceability Matrix](../M3_VERIFICATION_AND_TRACEABILITY.md) records the observed outcomes, live-operation evidence, and remaining verification limitations.

### 4.1 Job capabilities are not universal

NeuroForge must not assume that every configured Jenkins job supports all available lifecycle and integration operations.

Support for the following depends on the actual job definition and its configuration:

- Cancellation.
- Rerun.
- SonarQube analysis.
- Container image publication.
- Deployment.

A configured connection or successfully discovered job does not establish these capabilities.

## 5. Related References

| Reference | Responsibility |
|---|---|
| [M3 Integrations and REST API](../M3_INTEGRATIONS_AND_API.md) | Shared endpoint inventory, access codes, request contracts, and response semantics. |
| [Security and Setup](../M3_SECURITY_AND_SETUP.md) | Connection security, outbound access, webhook authentication, and replay handling. |
| [Jenkins Pipeline Reference](JENKINS_PIPELINE_REFERENCE.md) | Checked-in `Jenkinsfile`, pipeline stages, parameters, and execution limitations. |
| [Standalone Jenkins SonarQube Analysis](JENKINS_SONARQUBE_ANALYSIS.md) | Separate Jenkins-based SonarQube analysis workflow. |
| [Verification and Traceability](../M3_VERIFICATION_AND_TRACEABILITY.md) | Observed provider behavior and verification boundaries. |