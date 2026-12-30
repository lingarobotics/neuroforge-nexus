# M3 Registry Publication and Artifact Evidence

This document records the historical project-scoped M3 image discovery and publication behavior. It is intentionally separate from the current [read-only OCI registry inventory reference](OCI_REGISTRY.md): registry discovery and publication evidence are distinct workflows. The [shared route inventory and request contracts](../../M3_INTEGRATIONS_AND_API.md) remain authoritative.

## Scope and distinction

The M3 artifact API associates a registry repository and project image records with CI evidence. The current OCI inventory architecture uses read-only registry profiles and observations. It does not replace or rewrite publication, deployment or build evidence.

The older project-scoped endpoint flow is listed under [Quality and container images](../../M3_INTEGRATIONS_AND_API.md#quality-and-container-images), with request fields in [JSON request fields](../../M3_INTEGRATIONS_AND_API.md#json-request-fields). The newer read-only profile and inventory boundaries are documented in [OCI Registry](OCI_REGISTRY.md).

## Registry discovery behavior

[ContainerRegistryClient](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/ContainerRegistryClient.java) uses Basic credentials or a supplied bearer token. It reads `/v2/_catalog?n=100`, tags and manifests. Compatibility with a particular registry’s catalog and authentication flow is **UNVERIFIED**.

[ContainerArtifactService.discoverImagesFromRegistry](../../../../../backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/ContainerArtifactService.java) skips responses without `Docker-Content-Digest`. It upserts by repository and digest, stores the tag, media type and manifest config size, and marks the record available and verified. Config size is distinct from full image size. Multiple tags for one digest can replace the displayed tag.

## Manual publication recording

`recordPublishedImage` accepts a digest and an optional BuildAttempt from the same project. Its format check requires a trimmed `sha256:` prefix and at least 15 characters; it does not validate all 64 hexadecimal digits.

With `verifyWithRegistry` enabled, a successful manifest HEAD marks the image verified. A failed check yields `UNVERIFIED`. Skipping the check can yield `AVAILABLE` with `digestVerified=false`. Neither path independently proves which build produced an image.

## Pipeline publication boundaries

The [GitHub Actions pipeline reference](../../github-actions/GITHUB_ACTIONS_PIPELINE_REFERENCE.md) and [Jenkins pipeline reference](../../jenkins/JENKINS_PIPELINE_REFERENCE.md) describe their individual configured build/push steps and limitations.

The [Actions](../../github-actions/GITHUB_ACTIONS_PIPELINE_REFERENCE.md) and [Jenkins](../../jenkins/JENKINS_PIPELINE_REFERENCE.md) references describe their conditional push steps and limitations. Neither pipeline definition submits a published digest to Nexus. Correlation labels are metadata; no automatic ingestion path from those labels to `ContainerImage.buildAttempt` was found.

## Evidence and immutable identity

CI publication evidence remains the authoritative source for build provenance. A mutable tag, timestamp, local image, or registry observation alone does not prove which BuildAttempt produced an image. The OCI digest is the immutable artifact identity; tags remain descriptive metadata.

The [implementation overview](../../M3_IMPLEMENTATION_OVERVIEW.md#analysis-and-image-evidence), [Docker observability architecture](../architecture/DOCKER_OBSERVABILITY_ARCHITECTURE.md) and [verification matrix](../../M3_VERIFICATION_AND_TRACEABILITY.md) describe the separate provenance and runtime-verification boundaries.
