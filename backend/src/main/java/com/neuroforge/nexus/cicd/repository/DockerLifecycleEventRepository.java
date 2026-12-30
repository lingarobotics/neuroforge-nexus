package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerLifecycleEvent;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerLifecycleEventRepository extends JpaRepository<DockerLifecycleEvent, Long> {
    Optional<DockerLifecycleEvent> findByEngineIncarnationIdAndEventFingerprint(Long incarnationId, String fingerprint);

    List<DockerLifecycleEvent> findByEngineIncarnationIdAndResourceIdOrderByEventTimeDesc(
            Long incarnationId, String resourceId, Pageable pageable);

    List<DockerLifecycleEvent> findByOrderByEventTimeDesc(Pageable pageable);
}
