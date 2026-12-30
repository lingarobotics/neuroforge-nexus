package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "docker_container_executions")
public class DockerContainerExecution {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "container_id", nullable = false)
    public DockerContainer container;

    @Column(name = "execution_sequence", nullable = false)
    public int executionSequence;

    @Column(name = "started_at")
    public Instant startedAt;

    @Column(name = "finished_at")
    public Instant finishedAt;

    @Column(name = "restart_count", nullable = false)
    public int restartCount;

    @Column(name = "termination_reason", length = 128)
    public String terminationReason;
}
