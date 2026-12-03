package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.DeactivationOutbox;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeactivationOutboxRepository extends JpaRepository<DeactivationOutbox, Long> {
    List<DeactivationOutbox> findTop20ByStatusAndNextAttemptAtBeforeOrderByNextAttemptAtAsc(
            String status, LocalDateTime before);

    List<DeactivationOutbox> findAllByUserIdAndStatus(Long userId, String status);

    Optional<DeactivationOutbox> findTopByUserIdOrderByIdDesc(Long userId);

    @Modifying
    @Query("update DeactivationOutbox event set event.status = 'PROCESSING', event.lockedBy = :worker, "
            + "event.lockedAt = :now, event.lastAttemptAt = :now, event.attempts = event.attempts + 1 "
            + "where event.id = :id and event.status = 'PENDING' and event.nextAttemptAt <= :now")
    int claimPending(
            @Param("id") Long id,
            @Param("worker") String worker,
            @Param("now") LocalDateTime now);

    @Modifying
    @Query("update DeactivationOutbox event set event.status = 'PENDING', event.lockedBy = null, "
            + "event.lockedAt = null where event.status = 'PROCESSING' and event.lockedAt < :staleAt")
    int releaseStaleClaims(@Param("staleAt") LocalDateTime staleAt);
}
