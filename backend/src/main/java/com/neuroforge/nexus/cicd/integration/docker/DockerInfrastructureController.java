package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.cicd.domain.DockerCollectionRun;
import com.neuroforge.nexus.cicd.domain.DockerContainer;
import com.neuroforge.nexus.cicd.domain.DockerContainerMetricSample;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineMetricSample;
import com.neuroforge.nexus.cicd.domain.DockerLifecycleEvent;
import com.neuroforge.nexus.cicd.domain.DockerLocalImage;
import com.neuroforge.nexus.cicd.integration.docker.DockerEngineController.DockerEngineDto;
import com.neuroforge.nexus.cicd.repository.DockerCollectionRunRepository;
import com.neuroforge.nexus.cicd.repository.DockerContainerMetricSampleRepository;
import com.neuroforge.nexus.cicd.repository.DockerContainerRepository;
import com.neuroforge.nexus.cicd.repository.DockerEngineConnectionRepository;
import com.neuroforge.nexus.cicd.repository.DockerEngineMetricSampleRepository;
import com.neuroforge.nexus.cicd.repository.DockerLifecycleEventRepository;
import com.neuroforge.nexus.cicd.repository.DockerLocalImageRepository;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only Docker infrastructure observability, inventory, metrics, and provenance endpoints.
 * Intentionally exposes zero container mutation, exec, log, pull, or rollback execution endpoints.
 */
@RestController
@RequestMapping("/api/v1/containers")
@PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
public class DockerInfrastructureController {

    private final DockerEngineConnectionRepository connections;
    private final DockerContainerRepository containers;
    private final DockerLocalImageRepository localImages;
    private final DockerCollectionRunRepository collectionRuns;
    private final DockerEngineMetricSampleRepository engineMetrics;
    private final DockerContainerMetricSampleRepository containerMetrics;
    private final DockerLifecycleEventRepository lifecycleEvents;
    private final DockerInventoryService inventoryService;
    private final DockerProvenanceService provenanceService;
    private final AccessService access;

    public DockerInfrastructureController(
            DockerEngineConnectionRepository connections,
            DockerContainerRepository containers,
            DockerLocalImageRepository localImages,
            DockerCollectionRunRepository collectionRuns,
            DockerEngineMetricSampleRepository engineMetrics,
            DockerContainerMetricSampleRepository containerMetrics,
            DockerLifecycleEventRepository lifecycleEvents,
            DockerInventoryService inventoryService,
            DockerProvenanceService provenanceService,
            AccessService access) {
        this.connections = connections;
        this.containers = containers;
        this.localImages = localImages;
        this.collectionRuns = collectionRuns;
        this.engineMetrics = engineMetrics;
        this.containerMetrics = containerMetrics;
        this.lifecycleEvents = lifecycleEvents;
        this.inventoryService = inventoryService;
        this.provenanceService = provenanceService;
        this.access = access;
    }

    @GetMapping("/overview")
    public ApiResponse<Map<String, Object>> overview() {
        List<DockerEngineConnection> all = connections.findAllByOrderByIdAsc();
        long healthy = all.stream().filter(c -> "HEALTHY".equals(c.lastHealthStatus.name())).count();
        long totalContainers = containers.countByRemovedAtIsNull();
        long runningContainers = containers.findByStateIgnoreCaseAndRemovedAtIsNull("running", PageRequest.of(0, 1)).getTotalElements();
        long totalLocalImages = localImages.countByRemovedAtIsNull();
        List<DockerLifecycleEvent> recentEvents = lifecycleEvents.findByOrderByEventTimeDesc(PageRequest.of(0, 20));
        return ok("Docker infrastructure overview", Map.of(
                "totalEngines", all.size(),
                "healthyEngines", healthy,
                "totalContainers", totalContainers,
                "runningContainers", runningContainers,
                "totalLocalImages", totalLocalImages,
                "engines", all.stream().map(DockerEngineDto::from).toList(),
                "recentEvents", recentEvents.stream().map(LifecycleEventDto::from).toList()));
    }

    @GetMapping("/engines/{engineId}")
    public ApiResponse<DockerEngineDto> getEngine(@PathVariable Long engineId) {
        return ok("Docker Engine details", DockerEngineDto.from(requireEngine(engineId)));
    }

    @GetMapping("/engines/{engineId}/capabilities")
    public ApiResponse<DockerEngineCapabilities> getCapabilities(@PathVariable Long engineId) {
        DockerEngineConnection c = requireEngine(engineId);
        return ok("Docker Engine capabilities",
                DockerEngineCapabilities.defaultForApi(c.negotiatedApiVersion != null ? c.negotiatedApiVersion : "1.43"));
    }

    @GetMapping("/engines/{engineId}/health")
    public ApiResponse<Map<String, Object>> getEngineHealth(@PathVariable Long engineId) {
        DockerEngineConnection c = requireEngine(engineId);
        return ok("Docker Engine health", Map.of(
                "engineId", c.id,
                "healthStatus", c.lastHealthStatus.name(),
                "message", c.lastHealthMessage != null ? c.lastHealthMessage : "",
                "monitoringEnabled", c.monitoringEnabled,
                "monitoringStatus", c.monitoringStatus.name(),
                "lastSuccessfulHealthAt", c.lastSuccessfulHealthAt != null ? c.lastSuccessfulHealthAt.toString() : ""));
    }

    @GetMapping("/engines/{engineId}/collection-status")
    public ApiResponse<Map<String, Object>> getCollectionStatus(@PathVariable Long engineId) {
        DockerEngineConnection c = requireEngine(engineId);
        List<DockerCollectionRun> latest = collectionRuns.findByEngineConnectionIdOrderByStartedAtDesc(
                engineId, PageRequest.of(0, 1));
        return ok("Collection status", Map.of(
                "engineId", c.id,
                "monitoringEnabled", c.monitoringEnabled,
                "monitoringStatus", c.monitoringStatus.name(),
                "lastSuccessfulInventoryAt", c.lastSuccessfulInventoryAt != null ? c.lastSuccessfulInventoryAt.toString() : "",
                "latestRun", latest.isEmpty() ? Map.of() : CollectionRunDto.from(latest.get(0))));
    }

    @GetMapping("/engines/{engineId}/collection-runs")
    public ApiResponse<List<CollectionRunDto>> getCollectionRuns(
            @PathVariable Long engineId,
            @RequestParam(defaultValue = "20") int limit) {
        requireEngine(engineId);
        int bounded = Math.min(Math.max(limit, 1), 100);
        return ok("Collection runs", collectionRuns.findByEngineConnectionIdOrderByStartedAtDesc(
                engineId, PageRequest.of(0, bounded)).stream().map(CollectionRunDto::from).toList());
    }

    @GetMapping("/engines/{engineId}/metrics")
    public ApiResponse<List<EngineMetricDto>> getEngineMetrics(
            @PathVariable Long engineId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        requireEngine(engineId);
        Instant end = to != null ? to : Instant.now();
        Instant start = from != null ? from : end.minusSeconds(3600);
        return ok("Engine metrics", engineMetrics
                .findByEngineIncarnationEngineConnectionIdAndSampledAtBetweenOrderBySampledAtAsc(engineId, start, end)
                .stream().map(EngineMetricDto::from).toList());
    }

    @PostMapping("/engines/{engineId}/monitoring")
    public ApiResponse<DockerEngineDto> setMonitoring(
            Authentication authentication,
            @PathVariable Long engineId,
            @RequestParam boolean enabled) {
        return ok("Monitoring policy updated",
                DockerEngineDto.from(inventoryService.setMonitoringEnabled(activeUser(authentication), engineId, enabled)));
    }

    @PostMapping("/engines/{engineId}/collect-now")
    public ApiResponse<CollectionRunDto> collectNow(@PathVariable Long engineId) {
        DockerCollectionRun run = inventoryService.collectInventoryAndStats(engineId);
        return ok("Collection cycle completed", CollectionRunDto.from(run));
    }

    public record RotateCredentialsRequest(
            @NotBlank @Size(max = 65536) String caCert,
            @NotBlank @Size(max = 65536) String clientCert,
            @NotBlank @Size(max = 65536) String clientKey) {
        @Override
        public String toString() {
            return "RotateCredentialsRequest[certs=[REDACTED]]";
        }
    }

    @PostMapping("/engines/{engineId}/rotate-credentials")
    public ApiResponse<DockerEngineDto> rotateCredentials(
            Authentication authentication,
            @PathVariable Long engineId,
            @Valid @RequestBody RotateCredentialsRequest request) {
        return ok("Credentials rotated",
                DockerEngineDto.from(inventoryService.rotateCredentials(
                        activeUser(authentication), engineId, request.caCert(), request.clientCert(), request.clientKey())));
    }

    @GetMapping("/inventory/containers")
    public ApiResponse<Page<ContainerInventoryDto>> listInventoryContainers(
            @RequestParam(required = false) Long engineId,
            @RequestParam(required = false) String state,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        int boundedSize = Math.min(Math.max(size, 1), 100);
        PageRequest pr = PageRequest.of(Math.max(page, 0), boundedSize, Sort.by("name").ascending().and(Sort.by("id").ascending()));
        Page<DockerContainer> result;
        if (engineId != null && state != null && !state.isBlank()) {
            result = containers.findByEngineIncarnationEngineConnectionIdAndStateIgnoreCaseAndRemovedAtIsNull(engineId, state, pr);
        } else if (engineId != null) {
            result = containers.findByEngineIncarnationEngineConnectionIdAndRemovedAtIsNull(engineId, pr);
        } else if (state != null && !state.isBlank()) {
            result = containers.findByStateIgnoreCaseAndRemovedAtIsNull(state, pr);
        } else {
            result = containers.findByRemovedAtIsNull(pr);
        }
        return ok("Persisted container inventory", result.map(ContainerInventoryDto::from));
    }

    @GetMapping("/inventory/containers/{observationId}")
    public ApiResponse<ContainerInventoryDto> getInventoryContainer(@PathVariable Long observationId) {
        DockerContainer c = containers.findById(observationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Container observation not found"));
        return ok("Container observation details", ContainerInventoryDto.from(c));
    }

    @GetMapping("/inventory/containers/{observationId}/metrics")
    public ApiResponse<List<ContainerMetricDto>> getContainerMetrics(
            @PathVariable Long observationId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        if (!containers.existsById(observationId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Container observation not found");
        }
        Instant end = to != null ? to : Instant.now();
        Instant start = from != null ? from : end.minusSeconds(3600);
        return ok("Container metric history",
                containerMetrics.findByExecutionContainerIdAndSampledAtBetweenOrderBySampledAtAsc(observationId, start, end)
                        .stream().map(ContainerMetricDto::from).toList());
    }

    @GetMapping("/inventory/containers/{observationId}/events")
    public ApiResponse<List<LifecycleEventDto>> getContainerEvents(@PathVariable Long observationId) {
        DockerContainer c = containers.findById(observationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Container observation not found"));
        return ok("Container lifecycle events",
                lifecycleEvents.findByEngineIncarnationIdAndResourceIdOrderByEventTimeDesc(
                        c.engineIncarnation.id, c.dockerContainerId, PageRequest.of(0, 50))
                        .stream().map(LifecycleEventDto::from).toList());
    }

    @GetMapping("/inventory/images")
    public ApiResponse<Page<LocalImageDto>> listInventoryImages(
            @RequestParam(required = false) Long engineId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        int boundedSize = Math.min(Math.max(size, 1), 100);
        PageRequest pr = PageRequest.of(Math.max(page, 0), boundedSize, Sort.by("lastSeenAt").descending().and(Sort.by("id").ascending()));
        Page<DockerLocalImage> result = engineId != null
                ? localImages.findByEngineIncarnationEngineConnectionIdAndRemovedAtIsNull(engineId, pr)
                : localImages.findByRemovedAtIsNull(pr);
        return ok("Persisted local image inventory", result.map(LocalImageDto::from));
    }

    @GetMapping("/inventory/images/{observationId}")
    public ApiResponse<LocalImageDto> getInventoryImage(@PathVariable Long observationId) {
        DockerLocalImage img = localImages.findById(observationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Local image observation not found"));
        return ok("Local image observation details", LocalImageDto.from(img));
    }

    @GetMapping("/inventory/images/{observationId}/provenance")
    public ApiResponse<DockerProvenanceService.ProvenanceReport> getImageProvenance(@PathVariable Long observationId) {
        return ok("Image provenance", provenanceService.getProvenance(observationId));
    }

    @GetMapping("/inventory/images/{observationId}/availability")
    public ApiResponse<DockerProvenanceService.AvailabilityReport> getImageAvailability(@PathVariable Long observationId) {
        return ok("Image availability", provenanceService.getAvailability(observationId));
    }

    public record CollectionRunDto(
            Long id, Long engineId, Long engineIncarnationId, String collectionType, String status,
            Instant startedAt, Instant completedAt, Long durationMs, int itemsRequested, int itemsObserved,
            int itemsFailed, String failureCategory, String safeFailureMessage, String correlationId) {
        public static CollectionRunDto from(DockerCollectionRun run) {
            return new CollectionRunDto(
                    run.id,
                    run.engineConnection != null ? run.engineConnection.id : null,
                    run.engineIncarnationId,
                    run.collectionType != null ? run.collectionType.name() : null,
                    run.status != null ? run.status.name() : null,
                    run.startedAt,
                    run.completedAt,
                    run.durationMs,
                    run.itemsRequested,
                    run.itemsObserved,
                    run.itemsFailed,
                    run.failureCategory,
                    run.safeFailureMessage,
                    run.correlationId);
        }
    }

    public record ContainerInventoryDto(
            Long id, Long engineId, String dockerContainerId, String name, String localImageId,
            String originalImageReference, String state, String healthStatus, Instant createdAt,
            Instant startedAt, Instant finishedAt, int restartCount, Instant firstSeenAt,
            Instant lastSeenAt, Instant missingSince, Instant removedAt, Long lastCompleteScanId) {
        public static ContainerInventoryDto from(DockerContainer c) {
            return new ContainerInventoryDto(
                    c.id,
                    c.engineIncarnation != null && c.engineIncarnation.engineConnection != null
                            ? c.engineIncarnation.engineConnection.id : null,
                    c.dockerContainerId, c.name, c.localImageId, c.originalImageReference,
                    c.state, c.healthStatus, c.createdAt, c.startedAt, c.finishedAt,
                    c.restartCount, c.firstSeenAt, c.lastSeenAt, c.missingSince,
                    c.removedAt, c.lastCompleteScanId);
        }
    }

    public record LocalImageDto(
            Long id, Long engineId, String dockerImageId, String repoTagsJson, String repoDigestsJson,
            Instant createdAt, Long sizeBytes, String architecture, String operatingSystem,
            String parentImageId, String configDigest, Instant firstSeenAt, Instant lastSeenAt,
            Instant missingSince, Instant removedAt) {
        public static LocalImageDto from(DockerLocalImage image) {
            return new LocalImageDto(
                    image.id,
                    image.engineIncarnation != null && image.engineIncarnation.engineConnection != null
                            ? image.engineIncarnation.engineConnection.id : null,
                    image.dockerImageId, image.repoTagsJson, image.repoDigestsJson,
                    image.createdAt, image.sizeBytes, image.architecture, image.operatingSystem,
                    image.parentImageId, image.configDigest, image.firstSeenAt, image.lastSeenAt,
                    image.missingSince, image.removedAt);
        }
    }

    public record EngineMetricDto(
            Long id, Instant sampledAt, int containersTotal, int containersRunning,
            int containersStopped, int containersPaused, int imagesTotal, Long imagesSizeBytes,
            Long collectionLatencyMs, boolean collectionComplete) {
        public static EngineMetricDto from(DockerEngineMetricSample metric) {
            return new EngineMetricDto(metric.id, metric.sampledAt, metric.containersTotal,
                    metric.containersRunning, metric.containersStopped, metric.containersPaused,
                    metric.imagesTotal, metric.imagesSizeBytes, metric.collectionLatencyMs,
                    metric.collectionComplete);
        }
    }

    public record ContainerMetricDto(
            Long id, Instant sampledAt, Long cpuTotalNs, Long systemCpuTotalNs, Integer onlineCpus,
            Double cpuPercent, Long memoryUsageBytes, Long memoryWorkingSetBytes, Long memoryLimitBytes,
            Double memoryPercent, Long networkRxBytes, Long networkTxBytes, Double networkRxBytesPerSecond,
            Double networkTxBytesPerSecond, Long blockReadBytes, Long blockWriteBytes,
            Double blockReadBytesPerSecond, Double blockWriteBytesPerSecond,
            String sampleQuality, Long collectionRunId) {
        public static ContainerMetricDto from(DockerContainerMetricSample metric) {
            return new ContainerMetricDto(
                    metric.id, metric.sampledAt, metric.cpuTotalNs, metric.systemCpuTotalNs,
                    metric.onlineCpus, metric.cpuPercent, metric.memoryUsageBytes,
                    metric.memoryWorkingSetBytes, metric.memoryLimitBytes, metric.memoryPercent,
                    metric.networkRxBytes, metric.networkTxBytes, metric.networkRxBytesPerSecond,
                    metric.networkTxBytesPerSecond, metric.blockReadBytes, metric.blockWriteBytes,
                    metric.blockReadBytesPerSecond, metric.blockWriteBytesPerSecond,
                    metric.sampleQuality != null ? metric.sampleQuality.name() : null,
                    metric.collectionRunId);
        }
    }

    public record LifecycleEventDto(
            Long id, Instant eventTime, Long eventTimeNano, String resourceType,
            String resourceId, String action, String sanitizedAttributes, Instant receivedAt) {
        public static LifecycleEventDto from(DockerLifecycleEvent event) {
            return new LifecycleEventDto(event.id, event.eventTime, event.eventTimeNano,
                    event.resourceType, event.resourceId, event.action,
                    event.sanitizedAttributes, event.receivedAt);
        }
    }

    private DockerEngineConnection requireEngine(Long engineId) {
        return connections.findById(engineId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Docker Engine connection not found"));
    }

    private UserAccount activeUser(Authentication authentication) {
        return access.currentUser(authentication)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No active employee account is associated with this Keycloak identity"));
    }

    private static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, message, data, Instant.now().toString(), UUID.randomUUID().toString());
    }
}
