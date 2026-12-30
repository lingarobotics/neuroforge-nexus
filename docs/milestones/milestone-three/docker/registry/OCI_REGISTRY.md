# Read-Only Registry Inventory

This document describes the current read-only OCI registry inventory implementation. It does not replace the historical project-scoped [M3 registry publication behavior](M3_REGISTRY_PUBLICATION.md).

The [M3 API reference](../../M3_INTEGRATIONS_AND_API.md) preserves the shared route and request contracts. See also the [Docker observability architecture](../architecture/DOCKER_OBSERVABILITY_ARCHITECTURE.md).

Implementation entry points:

- [RegistryInventoryService](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/RegistryInventoryService.java)
- [OciInventory](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/OciInventory.java)
- [RegistryReconciliation](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/RegistryReconciliation.java)
- [DockerProvenanceService](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerProvenanceService.java)

## R0. Architectural Decisions

### Backward Compatibility and Data Ownership

- Preserve the M3 `ProviderConnection` identifiers, `DOCKER_REGISTRY` provider type, v1 encrypted credentials, repository associations, project image DTOs, CI evidence snapshots, and deployment checks.
- Retain the M3 artifact tag as a compatibility field. Remote registry tags maintain independent identities.
- CI publication evidence remains authoritative for build provenance. Registry discovery must never create or modify publication, deployment, or build records.
- Treat discovery as an observation workflow, not a replacement for existing CI/CD evidence.

### Registry Identity and Credential Isolation

- Treat the registered base URL as the registry distribution origin.
- Keep registry kind, namespace, and read authentication independent of CI runner publishing credentials.
- Never provide a publisher credential through the registry read-connection workflow.
- Do not generate additional production encryption keys.
- Any future encryption-key separation requires:
  1. A separately provisioned encryption key.
  2. An envelope containing the key ID and encryption context.
  3. Dual-reader compatibility.
  4. An audited re-encryption rollout.
  5. Retirement of v1 only after successful migration.

### Authorization Boundaries

- Global registry discovery and local observation access are administrator-only operations.
- Project readers must use existing project APIs with membership validation.
- Only administrators can grant project access to profiled registry connections.
- Registry discovery must not bypass existing project authorization boundaries.

### Docker and Registry Provenance

- Docker inventory collection remains independent of registry discovery.
- The original digest-only provenance helper had no production caller.
- Reconciliation requires an explicitly configured repository, an immutable digest, and platform evidence.
- Preserve multiple verified producers for the same image artifact.
- A registry observation, local image presence, immutable manifest, and verified CI attempt represent distinct evidence sources.

### Collection and Mutation Constraints

- Use manually initiated, bounded collection.
- Preserve previously stored observations when a scan is incomplete.
- Do not introduce Docker Engine calls into registry discovery.
- Do not introduce registry mutations, automatic publication, or cross-registry image copies.

## R1. Operator Workflow

### Registration Preconditions

For a local anonymous Generic OCI registry:

- Configure an explicit loopback HTTP distribution origin, such as `http://localhost:5000`.
- The backend classifies loopback destinations as private, even when the private-destination checkbox is not selected.
- Require destination approval before connection testing.
- Permit registry credentials only over HTTPS. The local anonymous example does not transmit registry credentials.
- An empty registry has no tags to discover.
- Docker Engine remains the independent source for local container and image inventory.

### R1.1. Register a Registry Connection

1. Complete normal Flyway startup.
2. Sign in as an administrator and open **Containers**.
3. Register a dedicated read identity using the registry's distribution origin without a path.
4. Use the Generic OCI provider for custom registry origins.
5. Use named profiles for:
   - Docker Hub: `registry-1.docker.io`
   - GitHub Container Registry: `ghcr.io`
   - Quay: `quay.io`
6. Approve private destinations before initiating connection probes.

The registry read identity must remain separate from CI runner publishing credentials.

For a local anonymous registry, use the explicit loopback HTTP configuration described in the registration preconditions. Credential-bearing registry connections must use HTTPS.

### R1.2. Test Connection and Read Authentication

1. Test the registered connection.
2. Treat a successful public probe as evidence of origin reachability, not as proof that configured credentials work.
3. Refresh tags for a known repository to verify registry read access.
4. Support the following authentication modes:
   - **Basic:** Respond to a Basic challenge or exchange credentials using the configured username and read credential.
   - **Direct bearer:** Supply an existing token to the distribution origin after validating the authentication challenge.
   - **Anonymous:** Exchange an anonymous authentication challenge where supported.

Credential transmission and authentication negotiation must follow the registered origin and validated authentication policy.

### R1.3. Discover Repositories

1. Discover public repositories by namespace. For GHCR, the namespace represents the organization.
2. Alternatively, register an explicit repository path.
3. Use the optional catalog endpoint for Generic OCI discovery.
4. Treat the namespace as a discovery filter, not an authorization grant.
5. Never attach stored credentials to provider directory requests.
6. Require Generic OCI token realms to be same-origin.
7. Permit Docker Hub's fixed authentication endpoint as an explicit exception.
8. Require a separately reviewed allowlist for registries that use additional authentication origins.

### R1.4. Inspect Tags and Manifests

1. Refresh tags for a configured repository.
2. Open **Manifests** to inspect image configuration, layers, and child platforms.
3. Select a local observation to re-verify its stored digest against the registry.
4. Treat the result as a point-in-time verification.

Keep the following evidence types distinct:

| Evidence | Meaning |
|---|---|
| Immutable manifest | Registry manifest identified by digest |
| Local presence | Image observed through Docker Engine |
| Registry read result | Result of the registry verification operation |
| Verified CI attempts | Authoritative CI publication evidence |

Project association must use the existing project artifact form. Only administrators can grant project access to profiled registry connections.

### R1.5. Collection History and Limits

- Collection history records synchronous operations.
- Refreshing the interface reads persisted observations and does not initiate another remote scan.
- Retry failed operations only after the indicated delay.
- Enforce the following collection boundaries:

| Resource | Maximum |
|---|---:|
| Pages | 10 |
| Repositories | 500 |
| Tags per repository | 100 |
| Unique manifests | 128 |

- Continuation values are safe page hints, never remote URLs.
- Retry operations restart from the beginning.
- Retain existing observations, including tags not encountered in subsequent scans.
- A last-seen timestamp is historical evidence, not a guarantee of current availability.

## R2. Database Rollout and Compatibility

### Migration

- Apply V21 through the normal Flyway startup process.
- Rehearse the migration against an isolated PostgreSQL copy before production rollout.
- Existing records retain a null registry kind and preserve their M3 compatibility contract.
- New registry profile records require the updated backend for negotiated authentication.

### Rollback Strategy

1. Stop registry collection.
2. Disable the use of newly introduced registry profiles.
3. Revert application binaries only after those operations are disabled.
4. Retain additive database tables and columns.

No data backfill or destructive database rollback is required.

The rollout preserves existing M3 records and avoids introducing a destructive migration dependency.