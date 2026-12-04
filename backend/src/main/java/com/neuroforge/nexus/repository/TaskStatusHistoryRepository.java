package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.TaskStatusHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TaskStatusHistoryRepository extends JpaRepository<TaskStatusHistory, Long> {
    List<TaskStatusHistory> findAllBySprintIdOrderByChangedAtAscIdAsc(Long sprintId);
}
