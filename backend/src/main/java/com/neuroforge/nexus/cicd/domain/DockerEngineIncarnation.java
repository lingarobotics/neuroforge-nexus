package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "docker_engine_incarnations")
public class DockerEngineIncarnation {
    public enum IdentityStatus { ACTIVE, RETIRED, IDENTITY_CHANGED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "engine_connection_id", nullable = false)
    public DockerEngineConnection engineConnection;

    @Column(name = "daemon_id", nullable = false, length = 128)
    public String daemonId;

    @Column(nullable = false)
    public long generation;

    @Column(name = "first_seen_at", nullable = false)
    public Instant firstSeenAt = Instant.now();

    @Column(name = "last_seen_at", nullable = false)
    public Instant lastSeenAt = Instant.now();

    @Column(name = "retired_at")
    public Instant retiredAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "identity_status", nullable = false, length = 32)
    public IdentityStatus identityStatus = IdentityStatus.ACTIVE;
}
