package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdImageBuildEvidence;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CicdImageBuildEvidenceRepository extends JpaRepository<CicdImageBuildEvidence, Long> {
    List<CicdImageBuildEvidence> findByImageId(Long imageId);

    List<CicdImageBuildEvidence> findByAttemptId(Long attemptId);
}
