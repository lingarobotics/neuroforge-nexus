package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdPublication;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CicdPublicationRepository extends JpaRepository<CicdPublication, Long> {
    boolean existsByAttemptIdAndRepositoryIdAndImageIdAndDigestAndState(
            Long attemptId, Long repositoryId, Long imageId, String digest, String state);

    List<CicdPublication> findByImageId(Long imageId);

    @Query("select p from CicdPublication p, ContainerImageRepository r where r.id=p.repositoryId and r.project.id=:projectId order by p.attemptId desc")
    List<CicdPublication> history(Long projectId);
}
