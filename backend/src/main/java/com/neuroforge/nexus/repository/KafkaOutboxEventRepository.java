package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.KafkaOutboxEvent;
import com.neuroforge.nexus.domain.KafkaOutboxStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface KafkaOutboxEventRepository extends JpaRepository<KafkaOutboxEvent, Long> {
    List<KafkaOutboxEvent> findTop20ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            KafkaOutboxStatus status, LocalDateTime now);

    List<KafkaOutboxEvent> findAllByTaskIdOrderByIdAsc(Long taskId);

    @Modifying
    @Query("""
            update KafkaOutboxEvent e
            set e.status = :pending, e.lockedBy = null, e.lockedAt = null
            where e.status = :processing and e.lockedAt < :staleBefore
            """)
    int releaseStaleClaims(
            @Param("processing") KafkaOutboxStatus processing,
            @Param("pending") KafkaOutboxStatus pending,
            @Param("staleBefore") LocalDateTime staleBefore);

    @Modifying
    @Query("""
            update KafkaOutboxEvent e
            set e.status = :processing, e.lockedBy = :workerId, e.lockedAt = :now
            where e.id = :id and e.status = :pending
            """)
    int claimPending(
            @Param("id") Long id,
            @Param("pending") KafkaOutboxStatus pending,
            @Param("processing") KafkaOutboxStatus processing,
            @Param("workerId") String workerId,
            @Param("now") LocalDateTime now);
}
