# Jenkins Pipeline Reference

This guide documents the configured behavior of the checked-in Jenkins pipeline and its implementation boundaries.

The presence of a pipeline definition does not certify that a Jenkins agent, credential, external service, or job is available or operational.

See the [Jenkins Integration Guide](JENKINS_INTEGRATION.md), the shared [M3 Integrations and REST API Reference](../M3_INTEGRATIONS_AND_API.md), and the [Verification and Traceability Matrix](../M3_VERIFICATION_AND_TRACEABILITY.md).

## 1. Checked-in Pipeline

The repository's [`Jenkinsfile`](../../../../Jenkinsfile) configures the following stages and conditional behavior:

| Capability | Configured behavior |
|---|---|
| Backend verification | Executes backend Maven tests. |
| SonarQube analysis | Runs the SonarQube scanner when `SONAR_HOST_URL` is present. |
| Container image build | Builds a Docker image when `OCI_IMAGE_REPO` is configured. |
| Container image publication | Pushes the image to the configured repository when the publication condition is met. |
| Image identification | Uses the Jenkins build number in image tags and attaches labels carrying the NeuroForge correlation UUID. |

### 1.1 External prerequisites

Pipeline execution depends on the Jenkins environment providing the required capabilities:

- An agent with the necessary build and container tooling.
- Valid SonarQube credentials and reachable SonarQube service when analysis is enabled.
- Registry connectivity and authentication when image publication is enabled.
- The required job parameters and environment configuration.

The checked-in `Jenkinsfile` does not establish that these external prerequisites are satisfied.

### 1.2 Deployment boundary

`TARGET_ENV` does not correspond to a deployment stage in the checked-in pipeline.

The configured image build and push therefore must not be interpreted as deployment execution.

Likewise, pushing an image does not automatically:

- Submit the published image digest to NeuroForge Nexus.
- Create or update a `ContainerImage` record.
- Associate the published image with a NeuroForge `BuildAttempt`.

The correlation UUID label is image metadata. It does not, by itself, trigger automatic artifact ingestion or association in Nexus.

## 2. Separate Jenkins SonarQube Analysis Job

The repository also contains [`Jenkinsfile.analysis`](../../../../Jenkinsfile.analysis).

This is a separate Jenkins analysis workflow, not an extension implicitly executed by the general `Jenkinsfile`.

Its execution requirements and archived evidence contract are documented in the [Standalone Jenkins SonarQube Analysis Guide](JENKINS_SONARQUBE_ANALYSIS.md).

The presence of this separate job does not establish that the general Jenkins pipeline automatically invokes it.

## 3. Correlation and Provider Execution

The NeuroForge execution service supplies `NEUROFORGE_CORRELATION_UUID` as a Jenkins job parameter.

The job must consume and preserve this value if its execution is expected to provide correlation evidence for the corresponding NeuroForge `BuildAttempt`.

### 3.1 Branch selection

The Jenkins client does not automatically map the NeuroForge pipeline branch to Jenkins SCM branch selection.

Any required branch selection must be implemented by the Jenkins job itself, using its parameters or pipeline logic.

A configured branch in NeuroForge is not sufficient evidence that Jenkins checked out that branch.

### 3.2 Queue and build tracking

The Jenkins client captures the queue identifier from the dispatch response's `Location` header.

It then:

1. Polls the Jenkins queue item.
2. Waits for `executable.number`.
3. Uses that build number to query the Jenkins job build.

The queue identifier and executable build number represent different stages of the Jenkins execution lifecycle.

For status mapping, cancellation behavior, and identifier limitations, see [Jenkins Integration: Dispatch, Correlation, and Polling](JENKINS_INTEGRATION.md#2-build-dispatch-and-correlation).

## 4. API and Verification References

The [shared API inventory](../M3_INTEGRATIONS_AND_API.md#connections-installations-and-repositories) remains authoritative for Jenkins connection and job-discovery routes.

The [JSON request contracts](../M3_INTEGRATIONS_AND_API.md#json-request-fields) document the request fields used when configuring pipelines and execution parameters.

The [Verification and Traceability Matrix](../M3_VERIFICATION_AND_TRACEABILITY.md) distinguishes checked-in pipeline configuration from observed provider execution and externally verified outcomes.

## 5. Implementation Boundaries

The following distinctions are important when interpreting the Jenkins integration:

| Checked-in or implemented behavior | Not established by the pipeline definition alone |
|---|---|
| Maven test stage is configured. | Successful execution on an available Jenkins agent. |
| Conditional SonarQube scanner stage is configured. | Successful analysis or quality-gate completion. |
| Conditional Docker build and push are configured. | Successful registry publication in a target environment. |
| Correlation UUID is supplied as a job parameter and used as image metadata. | Automatic ingestion of the published digest into Nexus. |
| `TARGET_ENV` is available as configuration. | Deployment execution or environment selection. |
| A separate `Jenkinsfile.analysis` exists. | Automatic invocation of that analysis job by the general pipeline. |