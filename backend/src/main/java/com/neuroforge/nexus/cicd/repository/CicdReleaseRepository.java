package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdRelease;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CicdReleaseRepository extends JpaRepository<CicdRelease, Long> {
    long countByProjectId(Long projectId);
    List<CicdRelease> findAllByProjectIdOrderByReleasedAtDesc(Long projectId);
    boolean existsByProjectIdAndVersion(Long projectId, String version);
}
