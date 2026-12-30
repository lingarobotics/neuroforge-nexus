package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.repository.DockerEngineConnectionRepository;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Isolated, bounded background scheduler for Docker Engine observation.
 * Monitoring is disabled by default (monitoringEnabled == false) and only runs
 * for explicitly enabled ACTIVE Engines.
 */
@Component
public class DockerCollectionScheduler {

    private static final Logger log = LoggerFactory.getLogger(DockerCollectionScheduler.class);

    private final DockerEngineConnectionRepository connections;
    private final DockerInventoryService inventoryService;
    private final DockerMetricsService metricsService;
    private final Set<Long> inFlightEngines = ConcurrentHashMap.newKeySet();
    private final ExecutorService workerPool = new ThreadPoolExecutor(
            2, 4, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(32),
            r -> {
                Thread t = new Thread(r, "docker-obs-worker");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardPolicy());

    public DockerCollectionScheduler(
            DockerEngineConnectionRepository connections,
            DockerInventoryService inventoryService,
            DockerMetricsService metricsService) {
        this.connections = connections;
        this.inventoryService = inventoryService;
        this.metricsService = metricsService;
    }

    @Scheduled(fixedDelayString = "${cicd.docker.collection-interval-ms:60000}")
    public void scheduleCollections() {
        List<DockerEngineConnection> all = connections.findAllByOrderByIdAsc();
        for (DockerEngineConnection conn : all) {
            if (!conn.monitoringEnabled || conn.status != ConnectionStatus.ACTIVE || !conn.hostApproved) {
                continue;
            }
            if (!inFlightEngines.add(conn.id)) {
                continue;
            }
            try {
                workerPool.submit(() -> {
                    try {
                        inventoryService.collectInventoryAndStats(conn.id);
                    } catch (Exception ex) {
                        log.warn("Scheduled Docker collection failed for engineId={}: {}",
                                conn.id, ex.getClass().getSimpleName());
                    } finally {
                        inFlightEngines.remove(conn.id);
                    }
                });
            } catch (RejectedExecutionException ex) {
                inFlightEngines.remove(conn.id);
                log.warn("Scheduled Docker collection rejected for engineId={}; engine remains eligible",
                        conn.id);
            }
        }
    }

    @Scheduled(cron = "${cicd.docker.retention-cron:0 15 3 * * *}")
    public void purgeExpiredMetrics() {
        Instant cutoff = Instant.now().minusSeconds(7L * 24L * 3600L);
        int deleted = metricsService.purgeOlderThan(cutoff);
        if (deleted > 0) {
            log.info("Purged {} expired Docker container metric samples older than 7 days", deleted);
        }
    }

    @PreDestroy
    public void shutdown() {
        workerPool.shutdown();
        try {
            if (!workerPool.awaitTermination(5, TimeUnit.SECONDS)) {
                workerPool.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            workerPool.shutdownNow();
        }
    }
}
