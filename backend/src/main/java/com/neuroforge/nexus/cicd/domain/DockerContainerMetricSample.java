package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "docker_container_metric_samples")
public class DockerContainerMetricSample {
    public enum SampleQuality { VALID, PARTIAL, RESET, GAP }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "execution_id", nullable = false)
    public DockerContainerExecution execution;

    @Column(name = "sampled_at", nullable = false)
    public Instant sampledAt;

    @Column(name = "received_at", nullable = false)
    public Instant receivedAt = Instant.now();

    @Column(name = "cpu_total_ns")
    public Long cpuTotalNs;

    @Column(name = "system_cpu_total_ns")
    public Long systemCpuTotalNs;

    @Column(name = "online_cpus")
    public Integer onlineCpus;

    @Column(name = "cpu_percent")
    public Double cpuPercent;

    @Column(name = "memory_usage_bytes")
    public Long memoryUsageBytes;

    @Column(name = "memory_working_set_bytes")
    public Long memoryWorkingSetBytes;

    @Column(name = "memory_limit_bytes")
    public Long memoryLimitBytes;

    @Column(name = "memory_percent")
    public Double memoryPercent;

    @Column(name = "network_rx_bytes")
    public Long networkRxBytes;

    @Column(name = "network_tx_bytes")
    public Long networkTxBytes;

    @Column(name = "network_rx_bytes_per_second")
    public Double networkRxBytesPerSecond;

    @Column(name = "network_tx_bytes_per_second")
    public Double networkTxBytesPerSecond;

    @Column(name = "block_read_bytes")
    public Long blockReadBytes;

    @Column(name = "block_write_bytes")
    public Long blockWriteBytes;

    @Column(name = "block_read_bytes_per_second")
    public Double blockReadBytesPerSecond;

    @Column(name = "block_write_bytes_per_second")
    public Double blockWriteBytesPerSecond;

    @Enumerated(EnumType.STRING)
    @Column(name = "sample_quality", nullable = false, length = 16)
    public SampleQuality sampleQuality = SampleQuality.VALID;

    @Column(name = "collection_run_id")
    public Long collectionRunId;
}
