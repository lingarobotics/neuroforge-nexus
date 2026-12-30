package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerCollectionRun;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerCollectionRunRepository extends JpaRepository<DockerCollectionRun, Long> {
    List<DockerCollectionRun> findByEngineConnectionIdOrderByStartedAtDesc(Long engineConnectionId, Pageable pageable);
}
