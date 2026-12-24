package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PipelineConfigurationRepository extends JpaRepository<PipelineConfiguration, Long> {
    List<PipelineConfiguration> findAllByProjectIdOrderByIdAsc(Long projectId);
    List<PipelineConfiguration> findAllByRepositoryIntegrationIdOrderByIdAsc(Long repositoryIntegrationId);
    long countByProjectId(Long projectId);
    long countByProjectIdAndEnabledTrue(Long projectId);
}
