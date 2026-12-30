package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.PipelineRevision;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PipelineRevisionRepository extends JpaRepository<PipelineRevision, Long> {
    List<PipelineRevision> findAllByPipelineIdOrderByRevisionNumberDesc(Long pipelineId);
}
