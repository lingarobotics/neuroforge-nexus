package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface CicdBuildAttemptRepository extends JpaRepository<CicdBuildAttempt, Long> {
    @Query("select a.id from CicdBuildAttempt a where a.evidenceUntil is not null order by a.id")
    List<Long> pendingEvidence();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a.id from CicdBuildAttempt a where a.id=:id and a.evidenceUntil is not null")
    Optional<Long> lockEvidence(Long id);

    List<CicdBuildAttempt> findAllByBuildIdOrderByAttemptNumberDesc(Long buildId);
    List<CicdBuildAttempt> findAllByPipelineIdOrderByIdDesc(Long pipelineId);
    Optional<CicdBuildAttempt> findByCorrelationUuid(String correlationUuid);
    @Query("select a.id from CicdBuildAttempt a where a.githubRunId = :runId")
    List<Long> findIdsByGithubRunId(Long runId);

    // Check the snapshot under a row lock only after the network round trip.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a.id from CicdBuildAttempt a
            where a.id = :id and a.status = :status
              and a.githubRunId is not distinct from :runId
              and a.githubRunAttempt is not distinct from :runAttempt
            """)
    Optional<Long> lockUnchangedAttempt(Long id, BuildStatus status, Long runId, Integer runAttempt);
    Optional<CicdBuildAttempt> findByJenkinsQueueId(Long jenkinsQueueId);
    List<CicdBuildAttempt> findAllByStatusIn(Collection<BuildStatus> statuses);

    @Query("select a.id from CicdBuildAttempt a where a.status in :statuses order by a.id")
    List<Long> findIdsByStatusIn(Collection<BuildStatus> statuses);

    interface ReconciliationTarget {
        Long getProjectId();
        ExecutionProvider getProvider();
    }

    @Query("""
            select a.build.project.id as projectId, a.executionProvider as provider
            from CicdBuildAttempt a where a.id = :attemptId
            """)
    Optional<ReconciliationTarget> findReconciliationTarget(Long attemptId);

    // Use nested FETCH subgraphs to stop at the build and the selected provider connection.
    @EntityGraph(attributePaths = {"build.branch", "triggeredBy", "recoveredBy",
            "pipeline.repositoryIntegration.githubInstallation.connection.baseUrl"})
    @Query("select a from CicdBuildAttempt a where a.id = :attemptId")
    Optional<CicdBuildAttempt> findForGitHubReconciliation(Long attemptId);

    @EntityGraph(attributePaths = {"build.branch", "triggeredBy", "recoveredBy",
            "pipeline.providerConnection.baseUrl"})
    @Query("select a from CicdBuildAttempt a where a.id = :attemptId")
    Optional<CicdBuildAttempt> findForJenkinsReconciliation(Long attemptId);

    @Query("select coalesce(max(a.attemptNumber), 0) from CicdBuildAttempt a where a.build.id = :buildId")
    int findMaxAttemptNumberByBuildId(Long buildId);
}
