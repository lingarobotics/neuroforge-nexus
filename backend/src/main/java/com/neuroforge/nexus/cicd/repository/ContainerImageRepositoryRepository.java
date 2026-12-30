package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.ContainerImageRepository;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContainerImageRepositoryRepository extends JpaRepository<ContainerImageRepository, Long> {
    List<ContainerImageRepository> findAllByProjectIdOrderByIdAsc(Long projectId);
    Optional<ContainerImageRepository> findByRegistryConnectionIdAndImageRepositoryAndProjectId(
            Long registryConnectionId, String imageRepository, Long projectId);
}
