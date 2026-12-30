package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerLocalImage;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerLocalImageRepository extends JpaRepository<DockerLocalImage, Long> {
    long countByRemovedAtIsNull();

    Optional<DockerLocalImage> findByEngineIncarnationIdAndDockerImageId(Long incarnationId, String dockerImageId);

    List<DockerLocalImage> findByEngineIncarnationIdAndRemovedAtIsNull(Long incarnationId);

    Page<DockerLocalImage> findByEngineIncarnationEngineConnectionIdAndRemovedAtIsNull(Long engineId, Pageable pageable);

    Page<DockerLocalImage> findByRemovedAtIsNull(Pageable pageable);
}
