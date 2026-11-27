package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.DeactivationOutbox;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeactivationOutboxRepository extends JpaRepository<DeactivationOutbox, Long> {
    List<DeactivationOutbox> findTop20ByStatusAndNextAttemptAtBeforeOrderByNextAttemptAtAsc(
            String status, LocalDateTime before);

    List<DeactivationOutbox> findAllByUserIdAndStatus(Long userId, String status);
}
