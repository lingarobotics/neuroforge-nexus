package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdPipelineStage;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CicdPipelineStageRepository extends JpaRepository<CicdPipelineStage, Long> {
    List<CicdPipelineStage> findAllByBuildAttemptIdOrderByStageOrderAscIdAsc(Long buildAttemptId);
    Optional<CicdPipelineStage> findByBuildAttemptIdAndStageName(Long buildAttemptId, String stageName);
}
