package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.HealthStatus;
import com.neuroforge.nexus.cicd.domain.DockerCollectionRun;
import com.neuroforge.nexus.cicd.domain.DockerCollectionRun.CollectionStatus;
import com.neuroforge.nexus.cicd.domain.DockerCollectionRun.CollectionType;
import com.neuroforge.nexus.cicd.domain.DockerContainer;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.MonitoringStatus;
import com.neuroforge.nexus.cicd.domain.DockerEngineIncarnation;
import com.neuroforge.nexus.cicd.domain.DockerEngineIncarnation.IdentityStatus;
import com.neuroforge.nexus.cicd.domain.DockerEngineMetricSample;
import com.neuroforge.nexus.cicd.domain.DockerLifecycleEvent;
import com.neuroforge.nexus.cicd.domain.DockerLocalImage;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerQuery;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerSnapshot;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerStatistics;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.DockerEventRecord;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EngineInfoSnapshot;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EngineVersionInfo;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EventBatch;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EventWindow;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageQuery;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageSnapshot;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageIdentity;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageInspection;
import com.neuroforge.nexus.cicd.repository.DockerCollectionRunRepository;
import com.neuroforge.nexus.cicd.repository.DockerContainerRepository;
import com.neuroforge.nexus.cicd.repository.DockerEngineConnectionRepository;
import com.neuroforge.nexus.cicd.repository.DockerEngineIncarnationRepository;
import com.neuroforge.nexus.cicd.repository.DockerEngineMetricSampleRepository;
import com.neuroforge.nexus.cicd.repository.DockerLifecycleEventRepository;
import com.neuroforge.nexus.cicd.repository.DockerLocalImageRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.cicd.security.CredentialEncryptionService;
import com.neuroforge.nexus.domain.UserAccount;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Coordinates multi-Engine inventory, incarnation identity tracking, credential rotation,
 * and monitoring lifecycle without holding database transactions across remote Docker calls.
 */
@Service
public class DockerInventoryService {

    private static final Logger LOG = LoggerFactory.getLogger(DockerInventoryService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final DockerEngineConnectionRepository connections;
    private final DockerEngineIncarnationRepository incarnations;
    private final DockerContainerRepository containers;
    private final DockerLocalImageRepository localImages;
    private final DockerCollectionRunRepository collectionRuns;
    private final DockerEngineMetricSampleRepository engineMetrics;
    private final DockerLifecycleEventRepository lifecycleEvents;
    private final DockerEngineReaderFactory readerFactory;
    private final DockerEngineClient engineClient;
    private final DockerMetricsService metricsService;
    private final CredentialEncryptionService encryption;
    private final CicdAccessService access;
    private final CicdAuditService audit;
    private final TransactionTemplate tx;
    private final Set<Long> inFlightEngines = ConcurrentHashMap.newKeySet();

    public DockerInventoryService(
            DockerEngineConnectionRepository connections,
            DockerEngineIncarnationRepository incarnations,
            DockerContainerRepository containers,
            DockerLocalImageRepository localImages,
            DockerCollectionRunRepository collectionRuns,
            DockerEngineMetricSampleRepository engineMetrics,
            DockerLifecycleEventRepository lifecycleEvents,
            DockerEngineReaderFactory readerFactory,
            DockerEngineClient engineClient,
            DockerMetricsService metricsService,
            CredentialEncryptionService encryption,
            CicdAccessService access,
            CicdAuditService audit,
            TransactionTemplate tx) {
        this.connections = connections;
        this.incarnations = incarnations;
        this.containers = containers;
        this.localImages = localImages;
        this.collectionRuns = collectionRuns;
        this.engineMetrics = engineMetrics;
        this.lifecycleEvents = lifecycleEvents;
        this.readerFactory = readerFactory;
        this.engineClient = engineClient;
        this.metricsService = metricsService;
        this.encryption = encryption;
        this.access = access;
        this.audit = audit;
        this.tx = tx;
    }

    public DockerEngineConnection setMonitoringEnabled(UserAccount actor, Long engineId, boolean enabled) {
        access.requireAdmin(actor, "configure Docker Engine monitoring");
        return tx.execute(status -> {
            DockerEngineConnection conn = connections.lockById(engineId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Docker Engine not found"));
            if (enabled && conn.status != ConnectionStatus.ACTIVE) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Only ACTIVE Engines can enable monitoring");
            }
            conn.monitoringEnabled = enabled;
            conn.monitoringStatus = enabled ? MonitoringStatus.ACTIVE : MonitoringStatus.DISABLED;
            conn = connections.save(conn);
            audit.record(enabled ? "DOCKER_ENGINE_MONITORING_ENABLED" : "DOCKER_ENGINE_MONITORING_DISABLED",
                    actor, "DOCKER_ENGINE", conn.id.toString(), Map.of());
            return conn;
        });
    }

    public DockerEngineConnection rotateCredentials(
            UserAccount actor, Long engineId, String caCert, String clientCert, String clientKey) {
        access.requireAdmin(actor, "rotate Docker Engine credentials");
        return tx.execute(status -> {
            DockerEngineConnection conn = connections.lockById(engineId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Docker Engine not found"));
            if (conn.status == ConnectionStatus.REVOKED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot rotate credentials for revoked Engine");
            }
            engineClient.validateTlsMaterial(
                    conn.endpointUrl, conn.connectionType, conn.tlsEnabled, caCert, clientCert, clientKey);
            conn.encryptedCaCert = encryption.encrypt(caCert);
            conn.encryptedClientCert = encryption.encrypt(clientCert);
            conn.encryptedClientKey = encryption.encrypt(clientKey);
            conn.credentialVersion += 1;
            conn.registrationGeneration += 1;
            conn = connections.save(conn);
            audit.record("DOCKER_ENGINE_CREDENTIAL_ROTATED", actor, "DOCKER_ENGINE", conn.id.toString(),
                    Map.of("credentialVersion", conn.credentialVersion));
            return conn;
        });
    }

    /**
     * Executes one complete inventory + stats + events collection cycle for an ACTIVE Engine
     * without holding any DB transaction during external HTTP/mTLS calls.
     */
    public DockerCollectionRun collectInventoryAndStats(Long engineId) {
        if (!inFlightEngines.add(engineId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Docker collection is already in progress for this Engine");
        }
        try {
            return collectInventoryAndStatsLocked(engineId);
        } finally {
            inFlightEngines.remove(engineId);
        }
    }

    private DockerCollectionRun collectInventoryAndStatsLocked(Long engineId) {
        DockerEngineConnection snapshot = tx.execute(status -> connections.findById(engineId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Docker Engine not found")));
        if (snapshot.status != ConnectionStatus.ACTIVE || !snapshot.hostApproved) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Docker Engine is not ACTIVE");
        }

        long startMs = System.currentTimeMillis();
        DockerCollectionRun run = tx.execute(status -> {
            DockerCollectionRun r = new DockerCollectionRun();
            r.engineConnection = snapshot;
            r.collectionType = CollectionType.INVENTORY;
            r.configurationGeneration = snapshot.registrationGeneration;
            r.status = CollectionStatus.RUNNING;
            r.correlationId = UUID.randomUUID().toString();
            return collectionRuns.save(r);
        });

        try {
            DockerEngineReader reader = readerFactory.openReader(snapshot);
            EngineVersionInfo ver = reader.version();
            EngineInfoSnapshot info = reader.information();
            List<ContainerSnapshot> containerList = reader.containers(new ContainerQuery(true, 2000));
            List<ImageSnapshot> imageList = reader.images(new ImageQuery(false));
            EventBatch events = reader.events(new EventWindow(
                    Instant.now().minusSeconds(60), Instant.now(), List.of("container", "image")));
            boolean containerInventoryComplete = containerList.size() < 2000;
            int[] itemsFailed = {0};

            // Collect one-shot stats for running containers outside any DB transaction
            List<ContainerStatistics> runningStats = new java.util.ArrayList<>();
            for (ContainerSnapshot c : containerList.stream()
                    .filter(c -> "running".equalsIgnoreCase(c.state()))
                    .limit(100)
                    .toList()) {
                try {
                    runningStats.add(reader.statistics(new DockerObservationDtos.ContainerIdentity(c.dockerContainerId())));
                } catch (Exception ex) {
                    itemsFailed[0]++;
                    LOG.warn("Docker container statistics unavailable engineId={} containerId={} category={}",
                            engineId, c.dockerContainerId(), ex.getClass().getSimpleName());
                }
            }

            long durationMs = System.currentTimeMillis() - startMs;

            return tx.execute(status -> {
                DockerEngineConnection current = connections.findById(engineId).orElseThrow();
                // Reject stale observations if connection was revoked or rotated mid-flight
                if (current.status != ConnectionStatus.ACTIVE
                        || current.registrationGeneration != snapshot.registrationGeneration) {
                    run.status = CollectionStatus.CANCELLED;
                    run.completedAt = Instant.now();
                    run.durationMs = durationMs;
                    run.safeFailureMessage = "Engine configuration changed during collection";
                    return collectionRuns.save(run);
                }

                String effectiveDaemonId = info.daemonId() != null ? info.daemonId() : "unknown-" + engineId;
                DockerEngineIncarnation incarnation = resolveIncarnation(current, effectiveDaemonId);

                current.engineVersion = ver.version();
                current.apiVersion = ver.apiVersion();
                current.minimumApiVersion = ver.minApiVersion();
                current.negotiatedApiVersion = reader.capabilities().negotiatedApiVersion();
                current.operatingSystem = info.operatingSystem();
                current.architecture = info.architecture();
                current.daemonId = effectiveDaemonId;
                current.lastHealthStatus = HealthStatus.HEALTHY;
                current.lastSuccessfulHealthAt = Instant.now();
                if (containerInventoryComplete && !events.truncated() && itemsFailed[0] == 0) {
                    current.lastSuccessfulInventoryAt = Instant.now();
                }
                connections.save(current);

                Instant now = Instant.now();
                Set<String> seenContainerIds = new HashSet<>();
                for (ContainerSnapshot cs : containerList) {
                    seenContainerIds.add(cs.dockerContainerId());
                    DockerContainer entity = containers
                            .findByEngineIncarnationIdAndDockerContainerId(incarnation.id, cs.dockerContainerId())
                            .orElseGet(DockerContainer::new);
                    entity.engineIncarnation = incarnation;
                    entity.dockerContainerId = cs.dockerContainerId();
                    entity.name = cs.name();
                    entity.localImageId = cs.localImageId();
                    entity.originalImageReference = cs.imageReference();
                    entity.state = cs.state() != null ? cs.state() : "unknown";
                    entity.createdAt = cs.createdAt();
                    entity.portsJson = toJsonQuiet(cs.ports());
                    entity.labelsJson = toJsonQuiet(cs.allowlistedLabels());
                    entity.lastSeenAt = now;
                    entity.missingSince = null;
                    entity.removedAt = null;
                    entity.lastCompleteScanId = run.id;
                    containers.save(entity);
                }

                if (containerInventoryComplete) {
                    for (DockerContainer existing : containers.findByEngineIncarnationIdAndRemovedAtIsNull(incarnation.id)) {
                        if (!seenContainerIds.contains(existing.dockerContainerId)) {
                            if (existing.missingSince == null) {
                                existing.missingSince = now;
                            }
                            existing.removedAt = now;
                            containers.save(existing);
                        }
                    }
                }

                Set<String> seenImageIds = new HashSet<>();
                for (ImageSnapshot is : imageList) {
                    seenImageIds.add(is.dockerImageId());
                    DockerLocalImage img = localImages
                            .findByEngineIncarnationIdAndDockerImageId(incarnation.id, is.dockerImageId())
                            .orElseGet(DockerLocalImage::new);
                    img.engineIncarnation = incarnation;
                    img.dockerImageId = is.dockerImageId();
                    img.repoTagsJson = toJsonQuiet(is.repoTags());
                    img.repoDigestsJson = toJsonQuiet(is.repoDigests());
                    img.createdAt = is.createdAt();
                    img.sizeBytes = is.sizeBytes();
                    try {
                        ImageInspection inspected = reader.inspectImage(new ImageIdentity(is.dockerImageId()));
                        img.architecture = inspected.architecture();
                        img.operatingSystem = inspected.operatingSystem();
                        img.parentImageId = inspected.parentImageId();
                        img.configDigest = is.dockerImageId();
                        if (inspected.createdAt() != null) {
                            img.createdAt = inspected.createdAt();
                        }
                        if (inspected.sizeBytes() != null) {
                            img.sizeBytes = inspected.sizeBytes();
                        }
                    } catch (Exception ex) {
                        itemsFailed[0]++;
                        LOG.warn("Docker image inspection unavailable engineId={} imageId={} category={}",
                                engineId, is.dockerImageId(), ex.getClass().getSimpleName());
                    }
                    img.lastSeenAt = now;
                    img.missingSince = null;
                    img.removedAt = null;
                    localImages.save(img);
                }

                for (DockerLocalImage existing : localImages.findByEngineIncarnationIdAndRemovedAtIsNull(incarnation.id)) {
                    if (!seenImageIds.contains(existing.dockerImageId)) {
                        if (existing.missingSince == null) {
                            existing.missingSince = now;
                        }
                        existing.removedAt = now;
                        localImages.save(existing);
                    }
                }

                for (ContainerStatistics st : runningStats) {
                    containers.findByEngineIncarnationIdAndDockerContainerId(incarnation.id, st.dockerContainerId())
                            .ifPresent(c -> metricsService.recordSample(c, st, run.id));
                }

                for (DockerEventRecord ev : events.events()) {
                    DockerEventRecord sanitizedEvent = sanitizeLifecycleEvent(ev);
                    String fp = eventFingerprint(sanitizedEvent);
                    if (lifecycleEvents.findByEngineIncarnationIdAndEventFingerprint(incarnation.id, fp).isEmpty()
                            && !hasLegacyEvent(incarnation.id, sanitizedEvent)) {
                        DockerLifecycleEvent entity = new DockerLifecycleEvent();
                        entity.engineIncarnation = incarnation;
                        entity.eventTime = sanitizedEvent.eventTime();
                        entity.eventTimeNano = sanitizedEvent.eventTimeNano();
                        entity.resourceType = sanitizedEvent.resourceType() != null ? sanitizedEvent.resourceType() : "unknown";
                        entity.resourceId = sanitizedEvent.resourceId() != null ? sanitizedEvent.resourceId() : "unknown";
                        entity.action = sanitizedEvent.action();
                        entity.eventFingerprint = fp;
                        entity.sanitizedAttributes = toJsonQuiet(sanitizedEvent.sanitizedAttributes());
                        lifecycleEvents.save(entity);
                    }
                }

                DockerEngineMetricSample em = new DockerEngineMetricSample();
                em.engineIncarnation = incarnation;
                em.sampledAt = now;
                em.containersTotal = info.containersTotal() != null ? info.containersTotal() : containerList.size();
                em.containersRunning = info.containersRunning() != null ? info.containersRunning() : 0;
                em.containersStopped = info.containersStopped() != null ? info.containersStopped() : 0;
                em.containersPaused = info.containersPaused() != null ? info.containersPaused() : 0;
                em.imagesTotal = info.imagesTotal() != null ? info.imagesTotal() : imageList.size();
                em.collectionLatencyMs = durationMs;
                em.collectionComplete = containerInventoryComplete && !events.truncated() && itemsFailed[0] == 0;
                engineMetrics.save(em);

                run.engineIncarnationId = incarnation.id;
                boolean partial = !containerInventoryComplete || events.truncated() || itemsFailed[0] > 0;
                run.status = partial ? CollectionStatus.PARTIAL : CollectionStatus.SUCCEEDED;
                run.completedAt = now;
                run.durationMs = durationMs;
                run.itemsObserved = containerList.size() + imageList.size();
                run.itemsFailed = itemsFailed[0];
                if (partial) {
                    run.safeFailureMessage = "Collection completed with partial inventory or observation data";
                    run.failureCategory = "PARTIAL_COLLECTION";
                }
                if (!containerInventoryComplete) {
                    run.safeFailureMessage = "Container inventory limit reached; removal reconciliation skipped";
                }
                return collectionRuns.save(run);
            });
        } catch (Exception ex) {
            long durationMs = System.currentTimeMillis() - startMs;
            LOG.warn("Docker inventory failed engineId={} runId={} correlationId={} category={} sqlState={}",
                    engineId, run.id, run.correlationId, ex.getClass().getSimpleName(), sqlState(ex));
            return tx.execute(status -> {
                run.status = CollectionStatus.FAILED;
                run.completedAt = Instant.now();
                run.durationMs = durationMs;
                run.failureCategory = ex.getClass().getSimpleName();
                run.safeFailureMessage = "Collection failed: " + ex.getClass().getSimpleName();
                return collectionRuns.save(run);
            });
        }
    }

    private static DockerEventRecord sanitizeLifecycleEvent(DockerEventRecord event) {
        String action = event.action() == null ? "unknown" : event.action().trim();
        if (action.isEmpty() || action.length() > 64) {
            action = "other";
        }
        String normalized = action.toLowerCase(Locale.ROOT);
        Set<String> allowed = Set.of(
                "start", "stop", "die", "destroy", "create", "pause", "unpause",
                "restart", "health_status", "oom", "pull", "push", "tag", "untag",
                "delete", "remove", "update", "exec");
        String safeAction = allowed.stream()
                .filter(normalized::startsWith)
                .findFirst()
                .orElse("other");
        return new DockerEventRecord(event.eventTime(), event.eventTimeNano(),
                event.resourceType(), event.resourceId(), safeAction, event.sanitizedAttributes());
    }

    static String eventFingerprint(DockerEventRecord event) {
        // Keep V19 time precision. A JSON array distinguishes nulls and embedded delimiters.
        byte[] identity = JSON.writeValueAsBytes(new Object[] {
                event.eventTime().toEpochMilli(), event.resourceType(), event.resourceId(), event.action()
        });
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(identity));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private boolean hasLegacyEvent(Long incarnationId, DockerEventRecord event) {
        // Overlapping collection windows can replay V19 rows. Verify fields because ':' was ambiguous.
        String legacy = event.eventTime().toEpochMilli() + ":" + event.resourceType() + ":"
                + event.resourceId() + ":" + event.action();
        return legacy.codePointCount(0, legacy.length()) <= 128
                && lifecycleEvents.findByEngineIncarnationIdAndEventFingerprint(incarnationId, legacy)
                        .filter(row -> row.resourceType.equals(event.resourceType() == null ? "unknown" : event.resourceType())
                                && row.resourceId.equals(event.resourceId() == null ? "unknown" : event.resourceId())
                                && row.action.equals(event.action() == null ? "unknown" : event.action()))
                        .isPresent();
    }

    private static String sqlState(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && sql.getSQLState().matches("[A-Z0-9]{5}")) {
                return sql.getSQLState();
            }
        }
        return "unknown";
    }

    private DockerEngineIncarnation resolveIncarnation(DockerEngineConnection conn, String daemonId) {
        var latestOpt = incarnations.findFirstByEngineConnectionIdAndIdentityStatusOrderByGenerationDesc(
                conn.id, IdentityStatus.ACTIVE);
        if (latestOpt.isPresent()) {
            DockerEngineIncarnation current = latestOpt.get();
            if (daemonId.equals(current.daemonId)) {
                current.lastSeenAt = Instant.now();
                return incarnations.save(current);
            }
            // Daemon identity changed unexpectedly: retire old incarnation and create a new one
            current.identityStatus = IdentityStatus.IDENTITY_CHANGED;
            current.retiredAt = Instant.now();
            incarnations.save(current);
            audit.record("DOCKER_ENGINE_IDENTITY_CHANGED", conn.createdBy, "DOCKER_ENGINE", conn.id.toString(),
                    Map.of("previousDaemonId", current.daemonId, "newDaemonId", daemonId));

            DockerEngineIncarnation next = new DockerEngineIncarnation();
            next.engineConnection = conn;
            next.daemonId = daemonId;
            next.generation = current.generation + 1;
            return incarnations.save(next);
        }
        DockerEngineIncarnation first = new DockerEngineIncarnation();
        first.engineConnection = conn;
        first.daemonId = daemonId;
        first.generation = 1L;
        return incarnations.save(first);
    }

    private static String toJsonQuiet(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception ex) {
            return "{}";
        }
    }
}
