package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerContainerMetricSample;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DockerContainerMetricSampleRepository extends JpaRepository<DockerContainerMetricSample, Long> {
    Optional<DockerContainerMetricSample> findFirstByExecutionIdOrderBySampledAtDesc(Long executionId);

    List<DockerContainerMetricSample> findByExecutionContainerIdAndSampledAtBetweenOrderBySampledAtAsc(
            Long containerId, Instant from, Instant to);

    @Modifying
    @Query("DELETE FROM DockerContainerMetricSample s WHERE s.sampledAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
