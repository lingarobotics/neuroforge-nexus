package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerEngineMetricSample;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerEngineMetricSampleRepository extends JpaRepository<DockerEngineMetricSample, Long> {
    List<DockerEngineMetricSample> findByEngineIncarnationEngineConnectionIdAndSampledAtBetweenOrderBySampledAtAsc(
            Long engineConnectionId, Instant from, Instant to);
}
