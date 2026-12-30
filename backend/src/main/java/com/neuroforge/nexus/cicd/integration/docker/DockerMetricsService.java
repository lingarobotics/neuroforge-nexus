package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.DockerContainer;
import com.neuroforge.nexus.cicd.domain.DockerContainerExecution;
import com.neuroforge.nexus.cicd.domain.DockerContainerMetricSample;
import com.neuroforge.nexus.cicd.domain.DockerContainerMetricSample.SampleQuality;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerStatistics;
import com.neuroforge.nexus.cicd.repository.DockerContainerExecutionRepository;
import com.neuroforge.nexus.cicd.repository.DockerContainerMetricSampleRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Normalizes Docker container resource statistics, computes CPU/memory/I/O rates
 * from successive valid samples, and enforces metric retention.
 */
@Service
public class DockerMetricsService {

    private final DockerContainerExecutionRepository executions;
    private final DockerContainerMetricSampleRepository samples;

    public DockerMetricsService(
            DockerContainerExecutionRepository executions,
            DockerContainerMetricSampleRepository samples) {
        this.executions = executions;
        this.samples = samples;
    }

    @Transactional
    public DockerContainerMetricSample recordSample(
            DockerContainer container,
            ContainerStatistics stats,
            Long collectionRunId) {
        DockerContainerExecution exec = executions.findFirstByContainerIdOrderByExecutionSequenceDesc(container.id)
                .orElseGet(() -> {
                    DockerContainerExecution e = new DockerContainerExecution();
                    e.container = container;
                    e.executionSequence = 1;
                    e.startedAt = container.startedAt;
                    e.restartCount = container.restartCount;
                    return executions.save(e);
                });

        // Start a new execution baseline if container restarted
        if (container.startedAt != null && exec.startedAt != null
                && !container.startedAt.equals(exec.startedAt)) {
            DockerContainerExecution next = new DockerContainerExecution();
            next.container = container;
            next.executionSequence = exec.executionSequence + 1;
            next.startedAt = container.startedAt;
            next.restartCount = container.restartCount;
            exec = executions.save(next);
        }

        Optional<DockerContainerMetricSample> prevOpt =
                samples.findFirstByExecutionIdOrderBySampledAtDesc(exec.id);

        DockerContainerMetricSample sample = new DockerContainerMetricSample();
        sample.execution = exec;
        sample.sampledAt = stats.sampledAt() != null ? stats.sampledAt() : Instant.now();
        sample.receivedAt = Instant.now();
        sample.cpuTotalNs = stats.cpuTotalNs();
        sample.systemCpuTotalNs = stats.systemCpuTotalNs();
        sample.onlineCpus = stats.onlineCpus();
        sample.memoryUsageBytes = stats.memoryUsageBytes();
        sample.memoryWorkingSetBytes = calculateWorkingSetBytes(stats.memoryUsageBytes(), stats.memoryCacheBytes());
        sample.memoryLimitBytes = stats.memoryLimitBytes();
        sample.memoryPercent = calculateMemoryPercent(sample.memoryWorkingSetBytes, stats.memoryLimitBytes());
        sample.networkRxBytes = stats.networkRxBytes();
        sample.networkTxBytes = stats.networkTxBytes();
        sample.blockReadBytes = stats.blockReadBytes();
        sample.blockWriteBytes = stats.blockWriteBytes();
        sample.collectionRunId = collectionRunId;

        if (prevOpt.isPresent()) {
            DockerContainerMetricSample prev = prevOpt.get();
            double elapsedSec = Duration.between(prev.sampledAt, sample.sampledAt).toMillis() / 1000.0;
            sample.cpuPercent = calculateCpuPercent(
                    prev.cpuTotalNs, prev.systemCpuTotalNs,
                    sample.cpuTotalNs, sample.systemCpuTotalNs,
                    sample.onlineCpus);
            sample.networkRxBytesPerSecond = calculateRatePerSecond(
                    prev.networkRxBytes, sample.networkRxBytes, elapsedSec);
            sample.networkTxBytesPerSecond = calculateRatePerSecond(
                    prev.networkTxBytes, sample.networkTxBytes, elapsedSec);
            sample.blockReadBytesPerSecond = calculateRatePerSecond(
                    prev.blockReadBytes, sample.blockReadBytes, elapsedSec);
            sample.blockWriteBytesPerSecond = calculateRatePerSecond(
                    prev.blockWriteBytes, sample.blockWriteBytes, elapsedSec);

            boolean counterReset = (prev.cpuTotalNs != null && sample.cpuTotalNs != null
                    && sample.cpuTotalNs < prev.cpuTotalNs);
            sample.sampleQuality = counterReset ? SampleQuality.RESET
                    : (sample.cpuPercent == null ? SampleQuality.PARTIAL : SampleQuality.VALID);
        } else {
            sample.sampleQuality = SampleQuality.PARTIAL;
        }

        return samples.save(sample);
    }

    @Transactional(readOnly = true)
    public List<DockerContainerMetricSample> getContainerHistory(Long containerId, Instant from, Instant to) {
        return samples.findByExecutionContainerIdAndSampledAtBetweenOrderBySampledAtAsc(containerId, from, to);
    }

    @Transactional
    public int purgeOlderThan(Instant cutoff) {
        return samples.deleteOlderThan(cutoff);
    }

    public static Double calculateCpuPercent(
            Long prevCpuNs, Long prevSysNs, Long currCpuNs, Long currSysNs, Integer onlineCpus) {
        if (prevCpuNs == null || prevSysNs == null || currCpuNs == null || currSysNs == null
                || onlineCpus == null || onlineCpus <= 0) {
            return null;
        }
        long cpuDelta = currCpuNs - prevCpuNs;
        long sysDelta = currSysNs - prevSysNs;
        if (cpuDelta < 0 || sysDelta <= 0) {
            return null;
        }
        return (cpuDelta / (double) sysDelta) * onlineCpus * 100.0;
    }

    public static Long calculateWorkingSetBytes(Long usageBytes, Long cacheBytes) {
        if (usageBytes == null) {
            return null;
        }
        long cache = cacheBytes != null ? Math.max(0L, cacheBytes) : 0L;
        return Math.max(0L, usageBytes - cache);
    }

    public static Double calculateMemoryPercent(Long workingSetBytes, Long limitBytes) {
        if (workingSetBytes == null || limitBytes == null || limitBytes <= 0) {
            return null;
        }
        return (workingSetBytes / (double) limitBytes) * 100.0;
    }

    public static Double calculateRatePerSecond(Long prevBytes, Long currBytes, double elapsedSeconds) {
        if (prevBytes == null || currBytes == null || elapsedSeconds <= 0.0) {
            return null;
        }
        long delta = currBytes - prevBytes;
        if (delta < 0) {
            return null;
        }
        return delta / elapsedSeconds;
    }
}
