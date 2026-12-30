package com.neuroforge.nexus.cicd.service;

import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically reconciles non-terminal and uncertain BuildAttempts
 * against GitHub Actions and Jenkins APIs.
 */
@Component
public class CicdReconciliationScheduler {
    private static final Logger logger = LoggerFactory.getLogger(CicdReconciliationScheduler.class);

    private final CicdBuildAttemptRepository attempts;
    private final BuildExecutionService buildService;

    public CicdReconciliationScheduler(
            CicdBuildAttemptRepository attempts,
            BuildExecutionService buildService) {
        this.attempts = attempts;
        this.buildService = buildService;
    }

    @Scheduled(fixedDelayString = "${cicd.reconciliation-poll-interval-ms:30000}")
    public void reconcileActiveAttempts() {
        List<Long> pending = attempts.findIdsByStatusIn(
                List.of(BuildStatus.QUEUED, BuildStatus.IN_PROGRESS, BuildStatus.OUTCOME_UNKNOWN));
        for (Long attemptId : pending) {
            try {
                buildService.reconcileScheduledAttempt(attemptId);
            } catch (Exception ex) {
                logger.warn("Reconciliation failed for BuildAttempt id={}: {}", attemptId, ex.getClass().getSimpleName());
            }
        }
    }
}
