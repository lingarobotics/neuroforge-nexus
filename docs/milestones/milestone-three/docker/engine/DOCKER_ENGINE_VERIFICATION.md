# Docker Engine Configuration, Connectivity and Inventory Verification

This guide records environment-specific Docker Engine and Gateway observations, not a general production acceptance. See the [M3 API reference](../../M3_INTEGRATIONS_AND_API.md), [Docker architecture](../architecture/DOCKER_OBSERVABILITY_ARCHITECTURE.md), and [collection persistence investigation](../observability/DOCKER_COLLECTION_FAILURE.md).

The application entry points are [DockerEngineController](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerEngineController.java) and [DockerEngineReaderFactory](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerEngineReaderFactory.java). The independent Gateway boundary is implemented by [Program.cs](../../../../../gateway/NeuroForge.DockerGateway/Program.cs) and [GatewayPolicy.cs](../../../../../gateway/NeuroForge.DockerGateway/GatewayPolicy.cs).

## Windows development environment

The Docker Engine and gateway configuration was verified on 29 December 2026. The following records the observed setup and results. No credentials, certificate contents or private keys are included.

1. The initial connectivity investigation identified Docker Desktop Engine 29.10.1 running on Windows. The local gateway connects to Docker through the Docker Desktop named pipe.
2. The gateway listens at `https://127.0.0.1:23760` and uses HTTPS with mutual TLS. The diagnostic client validated the gateway's server certificate and authenticated using the configured client certificate.
3. Read-only Docker Engine API requests completed successfully. The daemon advertised API version 1.57, and NeuroForge negotiated API version 1.47. The versioned events endpoint also returned HTTP 200.
4. Engine registration through the NeuroForge UI completed successfully. The connection reached `ACTIVE`, and its health check reported `HEALTHY`.
5. Read-only inventory inspection returned 10 containers and 14 images. These counts reflect the state observed during that inspection and are not expected to remain constant.

This verification establishes Docker Engine connectivity, gateway TLS/mTLS operation, application registration, health status and read access to the Engine API.

It does not establish successful persistence of the collected inventory in the NeuroForge database. That is covered separately by the collection and persistence verification.