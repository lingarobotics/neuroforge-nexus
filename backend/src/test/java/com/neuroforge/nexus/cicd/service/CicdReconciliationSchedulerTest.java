package com.neuroforge.nexus.cicd.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

class CicdReconciliationSchedulerTest {
    @Test
    void pollsOnlyEligibleIdsAndContinuesAfterEachFailure() throws ReflectiveOperationException {
        var attempts = mock(CicdBuildAttemptRepository.class);
        var builds = mock(BuildExecutionService.class);
        var scheduler = new CicdReconciliationScheduler(attempts, builds);
        var eligible = List.of(BuildStatus.QUEUED, BuildStatus.IN_PROGRESS, BuildStatus.OUTCOME_UNKNOWN);
        when(attempts.findIdsByStatusIn(eligible)).thenReturn(List.of(1L, 2L, 3L));
        doThrow(new IllegalStateException()).when(builds).reconcileScheduledAttempt(2L);

        scheduler.reconcileActiveAttempts();

        var order = inOrder(attempts, builds);
        order.verify(attempts).findIdsByStatusIn(eligible);
        order.verify(builds).reconcileScheduledAttempt(1L);
        order.verify(builds).reconcileScheduledAttempt(2L);
        order.verify(builds).reconcileScheduledAttempt(3L);
        verifyNoMoreInteractions(attempts, builds);
        var schedule = CicdReconciliationScheduler.class.getMethod("reconcileActiveAttempts")
                .getAnnotation(Scheduled.class);
        assertThat(schedule.fixedDelayString()).isEqualTo("${cicd.reconciliation-poll-interval-ms:30000}");
    }
}
