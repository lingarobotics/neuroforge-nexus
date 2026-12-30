package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerImageArtifactLink;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerImageArtifactLinkRepository extends JpaRepository<DockerImageArtifactLink, Long> {
    List<DockerImageArtifactLink> findByLocalImageId(Long localImageId);

    Optional<DockerImageArtifactLink> findByLocalImageIdAndContainerImageIdAndMatchMethod(
            Long localImageId, Long containerImageId, DockerImageArtifactLink.MatchMethod matchMethod);
}
