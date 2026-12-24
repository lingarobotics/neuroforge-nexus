package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdBuild;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CicdBuildRepository extends JpaRepository<CicdBuild, Long> {
    interface BuildCount {
        BuildStatus getStatus();
        ExecutionProvider getProvider();
        long getTotal();
    }

    @Query("""
            select b.status as status, b.pipeline.executionProvider as provider, count(b) as total
            from CicdBuild b where b.project.id = :projectId
            group by b.status, b.pipeline.executionProvider
            """)
    List<BuildCount> countByStatusAndProvider(Long projectId);

    @Query("""
            select avg(a.durationSeconds) from CicdBuild b
            join CicdBuildAttempt a on a.id = b.latestAttemptId
            where b.project.id = :projectId
            """)
    Optional<Double> averageLatestDuration(Long projectId);

    List<CicdBuild> findAllByProjectIdOrderByIdDesc(Long projectId);
    List<CicdBuild> findAllByPipelineIdOrderByBuildNumberDesc(Long pipelineId);

    @Query("select coalesce(max(b.buildNumber), 0) from CicdBuild b where b.pipeline.id = :pipelineId")
    int findMaxBuildNumberByPipelineId(Long pipelineId);

    Optional<CicdBuild> findByPipelineIdAndBuildNumber(Long pipelineId, Integer buildNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from CicdBuild b where b.id = :buildId")
    Optional<CicdBuild> findByIdForUpdate(@Param("buildId") Long buildId);
}
