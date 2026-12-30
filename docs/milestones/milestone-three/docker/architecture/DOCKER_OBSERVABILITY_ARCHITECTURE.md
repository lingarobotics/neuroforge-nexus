# NeuroForge Nexus M3: Docker Infrastructure Observability Architecture

## Scope

Docker infrastructure observability is implemented across seven design areas, D1–D7.

Use the [M3 implementation overview](../../M3_IMPLEMENTATION_OVERVIEW.md) for shared lifecycle context. Related feature guides cover [Engine verification](../engine/DOCKER_ENGINE_VERIFICATION.md), [collection failure and persistence](../observability/DOCKER_COLLECTION_FAILURE.md), the [read-only OCI inventory](../registry/OCI_REGISTRY.md), and [historical registry publication](../registry/M3_REGISTRY_PUBLICATION.md).

Implementation entry points include [DockerEngineReaderFactory](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerEngineReaderFactory.java), [DockerInventoryService](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerInventoryService.java), [DockerMetricsService](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerMetricsService.java), [DockerProvenanceService](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerProvenanceService.java), [RegistryInventoryService](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/RegistryInventoryService.java), [gateway policy](../../../../../gateway/NeuroForge.DockerGateway/GatewayPolicy.cs) and [gateway host](../../../../../gateway/NeuroForge.DockerGateway/Program.cs).

### D1. Transport Abstraction

Introduces a transport abstraction for Docker Engine communication through:

- `DockerEngineReader`
- `DockerEngineReaderFactory`
- `DockerEngineCapabilities`
- `DockerObservationDtos`

Docker API version negotiation supports the tested application range of `1.43`–`1.47`.

The database changes are introduced through the additive migration `V18__docker_observability_d1_transport.sql`.

### D2. Windows Docker Desktop Gateway

Provides a standalone .NET 10 LTS gateway for accessing Docker Desktop on Windows.

The gateway resides in `gateway/NeuroForge.DockerGateway/` and forwards requests to the local Docker Desktop named pipe.

Its security boundaries include:

- Loopback-only HTTPS access.
- Mutual TLS authentication.
- An independent operation allowlist implemented in `GatewayPolicy.cs`.
- Removal of sensitive `Config.Env`, `Cmd` and `Entrypoint` fields from responses.
- Dedicated xUnit policy tests under `gateway/NeuroForge.DockerGateway.Tests/`.

The gateway provides the transport required by Windows development environments without exposing the Docker named pipe directly to the application.

### D3. Multi-Engine Inventory

Introduces persistence and collection support for multiple Docker Engines.

The schema is extended through `V19__docker_observability_d3_to_d7.sql`.

The implementation includes:

- `DockerEngineIncarnation`
- `DockerContainer`
- `DockerLocalImage`
- `DockerCollectionRun`
- `DockerCollectionLease`
- `DockerInventoryService`

External Docker API calls are performed outside database write transactions. Inventory persistence and reconciliation are handled separately.

Incomplete or capped container scans must not trigger destructive removal reconciliation. A partial collection must preserve the last complete inventory state.

### D4. Resource Monitoring and History

Adds historical resource observations and Docker lifecycle tracking through:

- `DockerMetricsService`
- `DockerLifecycleEvent`
- `DockerCollectionScheduler`

Collected metrics include CPU usage derived from CPU deltas, working-set memory, network and block I/O rates, and restart baselines.

Historical metric data is subject to a seven-day retention purge.

Monitoring is disabled by default. Collection scheduling and historical observation begin only when monitoring is explicitly enabled.

### D5. Image Provenance and Build Timing

Introduces `DockerProvenanceService` and `DockerImageArtifactLink` to correlate local Docker images with existing NeuroForge build and publication records.

The association uses immutable image digests to link local images with verified:

- `ContainerImage`
- `CicdPublication`
- `CicdBuildAttempt`
- `CicdImageBuildEvidence`

Build timing is associated only when supported by trusted pipeline evidence. Missing timing information must not be inferred from unrelated pipeline durations.

### D6. Hardening

Adds operational safeguards for Docker Engine connections and collection workloads.

The implementation includes:

- Credential rotation through `POST /api/v1/containers/engines/{id}/rotate-credentials`.
- Engine incarnation identity-change detection.
- A bounded collection worker pool.
- Per-Engine collection isolation.
- Protection against overlapping collection requests.

Collection coordination must preserve correct in-flight state when work is rejected or fails.

### D7. Milestone 3 Availability and Readiness

Adds image retention and availability metadata to `container_images`.

Supported statuses are:

- `PROTECTED`
- `POLICY_CONFIRMED`
- `UNKNOWN`
- `AT_RISK`
- `EXPIRED`
- `MISSING`

Read-only availability reporting is exposed through:

`GET /api/v1/containers/inventory/images/{id}/availability`

This milestone provides visibility into image availability and retention status. It does not execute rollback operations or expose container mutation endpoints.

## Operational safeguards

The Docker infrastructure integration follows these constraints:

- Monitoring is disabled by default through `monitoring_enabled = FALSE`.
- Docker Engine access is read-only at the NeuroForge transport boundary (`DockerEngineReader`).
- The Windows gateway independently enforces its operation allowlist through `GatewayPolicy`.
- Sensitive container configuration fields are removed from gateway responses.
- Existing M3 `DockerEngineController` endpoints are preserved.
- `OutboundConnectionGuard` remains in place for outbound connection protection.
- `CredentialEncryptionService` remains responsible for credential encryption.

Docker inventory collection, observability and availability reporting do not grant the application permission to create, start, stop, modify or delete Docker resources.

These safeguards define the boundary between infrastructure visibility and infrastructure control.