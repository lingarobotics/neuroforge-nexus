package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "docker_collection_runs")
public class DockerCollectionRun {
    public enum CollectionType { INVENTORY, STATS, EVENTS, DISK_USAGE }
    public enum CollectionStatus { RUNNING, SUCCEEDED, PARTIAL, FAILED, SKIPPED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "engine_connection_id", nullable = false)
    public DockerEngineConnection engineConnection;

    @Column(name = "engine_incarnation_id")
    public Long engineIncarnationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "collection_type", nullable = false, length = 32)
    public CollectionType collectionType;

    @Column(name = "configuration_generation", nullable = false)
    public long configurationGeneration = 1L;

    @Column(name = "started_at", nullable = false)
    public Instant startedAt = Instant.now();

    @Column(name = "completed_at")
    public Instant completedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    public CollectionStatus status = CollectionStatus.RUNNING;

    @Column(name = "duration_ms")
    public Long durationMs;

    @Column(name = "items_requested", nullable = false)
    public int itemsRequested;

    @Column(name = "items_observed", nullable = false)
    public int itemsObserved;

    @Column(name = "items_failed", nullable = false)
    public int itemsFailed;

    @Column(name = "failure_category", length = 64)
    public String failureCategory;

    @Column(name = "safe_failure_message", length = 500)
    public String safeFailureMessage;

    @Column(name = "correlation_id", length = 64)
    public String correlationId;
}
