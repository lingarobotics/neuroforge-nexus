package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "docker_containers")
public class DockerContainer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "engine_incarnation_id", nullable = false)
    public DockerEngineIncarnation engineIncarnation;

    @Column(name = "docker_container_id", nullable = false, length = 128)
    public String dockerContainerId;

    @Column(length = 255)
    public String name;

    @Column(name = "local_image_id", length = 128)
    public String localImageId;

    @Column(name = "original_image_reference", length = 500)
    public String originalImageReference;

    @Column(nullable = false, length = 32)
    public String state;

    @Column(name = "health_status", length = 32)
    public String healthStatus;

    @Column(name = "created_at")
    public Instant createdAt;

    @Column(name = "started_at")
    public Instant startedAt;

    @Column(name = "finished_at")
    public Instant finishedAt;

    @Column(name = "restart_count", nullable = false)
    public int restartCount;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "ports_json", columnDefinition = "jsonb")
    public String portsJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "mounts_json", columnDefinition = "jsonb")
    public String mountsJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "labels_json", columnDefinition = "jsonb")
    public String labelsJson;

    @Column(name = "first_seen_at", nullable = false)
    public Instant firstSeenAt = Instant.now();

    @Column(name = "last_seen_at", nullable = false)
    public Instant lastSeenAt = Instant.now();

    @Column(name = "missing_since")
    public Instant missingSince;

    @Column(name = "removed_at")
    public Instant removedAt;

    @Column(name = "last_complete_scan_id")
    public Long lastCompleteScanId;
}
