package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerContainerExecution;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerContainerExecutionRepository extends JpaRepository<DockerContainerExecution, Long> {
    Optional<DockerContainerExecution> findFirstByContainerIdOrderByExecutionSequenceDesc(Long containerId);
}
