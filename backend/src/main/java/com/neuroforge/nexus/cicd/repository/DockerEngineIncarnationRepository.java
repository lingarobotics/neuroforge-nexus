package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerEngineIncarnation;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerEngineIncarnationRepository extends JpaRepository<DockerEngineIncarnation, Long> {
    Optional<DockerEngineIncarnation> findFirstByEngineConnectionIdAndIdentityStatusOrderByGenerationDesc(
            Long engineConnectionId, DockerEngineIncarnation.IdentityStatus status);

    List<DockerEngineIncarnation> findByEngineConnectionIdOrderByGenerationDesc(Long engineConnectionId);
}
