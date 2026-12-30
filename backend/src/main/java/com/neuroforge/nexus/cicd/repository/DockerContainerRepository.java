package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerContainer;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerContainerRepository extends JpaRepository<DockerContainer, Long> {
    long countByRemovedAtIsNull();

    Optional<DockerContainer> findByEngineIncarnationIdAndDockerContainerId(Long incarnationId, String dockerContainerId);

    List<DockerContainer> findByEngineIncarnationIdAndRemovedAtIsNull(Long incarnationId);

    Page<DockerContainer> findByEngineIncarnationEngineConnectionIdAndRemovedAtIsNull(Long engineId, Pageable pageable);

    Page<DockerContainer> findByRemovedAtIsNull(Pageable pageable);

    Page<DockerContainer> findByStateIgnoreCaseAndRemovedAtIsNull(String state, Pageable pageable);

    Page<DockerContainer> findByEngineIncarnationEngineConnectionIdAndStateIgnoreCaseAndRemovedAtIsNull(
            Long engineId, String state, Pageable pageable);
}
