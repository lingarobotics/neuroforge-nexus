package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "docker_lifecycle_events")
public class DockerLifecycleEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "engine_incarnation_id", nullable = false)
    public DockerEngineIncarnation engineIncarnation;

    @Column(name = "event_time", nullable = false)
    public Instant eventTime;

    @Column(name = "event_time_nano")
    public Long eventTimeNano;

    @Column(name = "resource_type", nullable = false, length = 32)
    public String resourceType;

    @Column(name = "resource_id", nullable = false, length = 128)
    public String resourceId;

    @Column(nullable = false, columnDefinition = "text")
    public String action;

    @Column(name = "event_fingerprint", nullable = false, length = 128)
    public String eventFingerprint;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sanitized_attributes", columnDefinition = "jsonb")
    public String sanitizedAttributes;

    @Column(name = "received_at", nullable = false)
    public Instant receivedAt = Instant.now();
}
