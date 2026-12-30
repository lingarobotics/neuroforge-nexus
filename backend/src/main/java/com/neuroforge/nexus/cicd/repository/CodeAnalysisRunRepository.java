package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CodeAnalysisRun;
import com.neuroforge.nexus.cicd.domain.CodeAnalysisRun.RunStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CodeAnalysisRunRepository extends JpaRepository<CodeAnalysisRun, Long> {
    List<CodeAnalysisRun> findAllByProjectIdOrderByIdDesc(Long projectId);

    java.util.Optional<CodeAnalysisRun> findByExecutionAttemptId(Long attemptId);

    List<CodeAnalysisRun> findAllByStatusIn(List<RunStatus> statuses);
}
