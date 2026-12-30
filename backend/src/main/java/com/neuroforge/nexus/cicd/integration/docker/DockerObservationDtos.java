package com.neuroforge.nexus.cicd.integration.docker;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Sanitized, read-only observation DTOs returned by DockerEngineReader.
 * Raw Docker inspection JSON, environment variables, and credentials are never exposed.
 */
public final class DockerObservationDtos {

    private DockerObservationDtos() {}

    public record ContainerQuery(boolean all, Integer limit) {}

    public record ImageQuery(boolean all) {}

    public record ContainerIdentity(String dockerContainerId) {}

    public record ImageIdentity(String dockerImageId) {}

    public record EventWindow(Instant since, Instant until, List<String> resourceTypes) {}

    public record EngineVersionInfo(
            String version,
            String apiVersion,
            String minApiVersion,
            String os,
            String arch) {}

    public record EngineInfoSnapshot(
            String daemonId,
            String name,
            String operatingSystem,
            String architecture,
            Integer ncpu,
            Long memTotalBytes,
            Integer containersTotal,
            Integer containersRunning,
            Integer containersPaused,
            Integer containersStopped,
            Integer imagesTotal) {}

    public record PortBindingSummary(
            String ip,
            Integer privatePort,
            Integer publicPort,
            String type) {}

    public record MountSummary(
            String type,
            String destination,
            String mode,
            Boolean rw,
            String sourceName) {}

    public record ContainerSnapshot(
            String dockerContainerId,
            String name,
            String imageReference,
            String localImageId,
            String state,
            String statusText,
            Instant createdAt,
            List<PortBindingSummary> ports,
            Map<String, String> allowlistedLabels) {}

    public record ContainerInspection(
            String dockerContainerId,
            String name,
            String localImageId,
            String imageReference,
            String state,
            String healthStatus,
            Instant createdAt,
            Instant startedAt,
            Instant finishedAt,
            Integer restartCount,
            Long cpuQuota,
            Long cpuPeriod,
            Long memoryLimitBytes,
            List<PortBindingSummary> ports,
            List<String> networks,
            List<MountSummary> mounts,
            Map<String, String> allowlistedLabels) {}

    public record ImageSnapshot(
            String dockerImageId,
            List<String> repoTags,
            List<String> repoDigests,
            Long sizeBytes,
            Instant createdAt) {}

    public record ImageInspection(
            String dockerImageId,
            List<String> repoTags,
            List<String> repoDigests,
            Long sizeBytes,
            Instant createdAt,
            String architecture,
            String operatingSystem,
            String parentImageId,
            String configDigest,
            List<String> rootFsLayers,
            Map<String, String> allowlistedLabels) {}

    public record ContainerStatistics(
            String dockerContainerId,
            Instant sampledAt,
            Long cpuTotalNs,
            Long systemCpuTotalNs,
            Integer onlineCpus,
            Long memoryUsageBytes,
            Long memoryCacheBytes,
            Long memoryLimitBytes,
            Long networkRxBytes,
            Long networkTxBytes,
            Long blockReadBytes,
            Long blockWriteBytes) {}

    public record EngineDiskUsage(
            Long imagesSizeBytes,
            Long containersSizeBytes,
            Long volumesSizeBytes,
            Long buildCacheSizeBytes) {}

    public record DockerEventRecord(
            Instant eventTime,
            Long eventTimeNano,
            String resourceType,
            String resourceId,
            String action,
            Map<String, String> sanitizedAttributes) {}

    public record EventBatch(
            List<DockerEventRecord> events,
            boolean truncated) {}
}
