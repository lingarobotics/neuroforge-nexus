# Read-only registry inventory

## R0 decisions

- Keep M3 ProviderConnection IDs, DOCKER_REGISTRY, v1 encrypted credentials, repository associations, project image DTOs, CI evidence snapshots and deployment checks. The M3 artifact tag remains a compatibility field. Remote tags have their own identity.
- The registered base URL is the distribution origin. Registry kind, namespace and read authentication are independent of CI runner publishing credentials. Never supply a publisher credential here. No new production keys are generated. Key separation requires a provisioned key, an envelope with key ID and context, dual readers and an audited re-encryption rollout before retiring v1.
- Global discovery and local observation access are admin operations. Project readers use the existing membership-checked project APIs. CI publication evidence stays authoritative. Discovery never writes publication, deployment or build records.
- Docker inventory runs independently. The original digest-only provenance helper had no production caller. Reconcile explicitly using a configured repository, immutable digest and platform evidence. Preserve multiple verified producers.
- Use manual bounded collection. Retain prior observations on incomplete scans. No Engine calls, registry mutations, automatic publication or cross-registry copies.

## Operator workflow

For a local anonymous Generic OCI registry, enter an explicit loopback HTTP origin such as `http://localhost:5000`. The backend classifies it as private even when the checkbox is clear. Approve the destination before testing. Credentials require HTTPS. An empty registry has no tags to discover. Docker Engine supplies the separate local image and container lists.

1. After normal Flyway startup, open Containers as an administrator. Register a dedicated read identity with an HTTPS distribution origin and no path. The generic provider accepts a custom origin. Named profiles bind to registry-1.docker.io, ghcr.io or quay.io. Approve a private destination before probing it.
2. Test the connection. A public probe can succeed before credentials are tested. Refresh tags on a known repository to verify read access. Basic mode supports a Basic challenge or an exchange using username and read credential. Direct bearer mode supplies an existing token to the distribution origin after a validated challenge. Anonymous mode can exchange an anonymous challenge.
3. Discover public repositories by namespace (organization for GHCR), or register an explicit path. Generic OCI uses the optional catalog. The namespace filters discovery and does not grant access. Provider directory requests never carry stored credentials. Generic token realms must be same-origin. Docker Hub also permits its fixed authentication endpoint. Registries with additional authentication origins require a separately reviewed allowlist.
4. Refresh tags. Open Manifests to inspect configuration, layers and child platforms. Choose a local observation to verify a stored digest again. The match is a point-in-time result. The immutable manifest, local presence, registry read result and verified CI attempts are distinct. Project association uses the existing project artifact form. Only administrators grant project access to profiled connections.
5. Collection history records synchronous operations. Refreshing reads stored data. Retry a failed operation after the indicated delay. Runs stop at 10 pages, 500 repositories, 100 tags or 128 unique manifests. Continuation is a safe page hint, never a remote URL. Retry starts at the beginning. Observations are retained, including tags that were not seen again. A last-seen timestamp is not a current availability guarantee.

## Rollout

Apply V21 through the normal Flyway process. Rehearse against an isolated PostgreSQL copy before rollout. Existing records have null registry kind. They retain their M3 contract. New profile rows require the new backend for negotiated authentication. Stop collecting and disable use of new profiles before reverting binaries. Leave additive tables and columns intact. No backfill or destructive rollback is required.
