package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "docker_engine_metric_samples")
public class DockerEngineMetricSample {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "engine_incarnation_id", nullable = false)
    public DockerEngineIncarnation engineIncarnation;

    @Column(name = "sampled_at", nullable = false)
    public Instant sampledAt = Instant.now();

    @Column(name = "containers_total", nullable = false)
    public int containersTotal;

    @Column(name = "containers_running", nullable = false)
    public int containersRunning;

    @Column(name = "containers_stopped", nullable = false)
    public int containersStopped;

    @Column(name = "containers_paused", nullable = false)
    public int containersPaused;

    @Column(name = "images_total", nullable = false)
    public int imagesTotal;

    @Column(name = "images_size_bytes")
    public Long imagesSizeBytes;

    @Column(name = "collection_latency_ms")
    public Long collectionLatencyMs;

    @Column(name = "collection_complete", nullable = false)
    public boolean collectionComplete = true;
}
