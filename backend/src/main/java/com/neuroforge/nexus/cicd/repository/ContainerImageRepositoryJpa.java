package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.ContainerImage;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContainerImageRepositoryJpa extends JpaRepository<ContainerImage, Long> {
    long countByProjectId(Long projectId);
    List<ContainerImage> findAllByProjectIdOrderByDiscoveredAtDesc(Long projectId);
    List<ContainerImage> findAllByImageRepositoryIdOrderByDiscoveredAtDesc(Long imageRepositoryId);
    List<ContainerImage> findAllByBuildAttemptIdOrderByDiscoveredAtDesc(Long buildAttemptId);
    Optional<ContainerImage> findByImageRepositoryIdAndDigest(Long imageRepositoryId, String digest);
    List<ContainerImage> findByDigest(String digest);
}
