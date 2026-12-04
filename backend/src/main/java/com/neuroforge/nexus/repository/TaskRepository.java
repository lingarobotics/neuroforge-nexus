package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.Task;
import com.neuroforge.nexus.domain.TaskPriority;
import com.neuroforge.nexus.domain.TaskStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TaskRepository extends JpaRepository<Task, Long> {
    List<Task> findAllBySprintIdOrderByIdAsc(Long sprintId);

    List<Task> findAllByProjectIdOrderByIdAsc(Long projectId);

    List<Task> findAllByAssigneeIdOrderByIdDesc(Long assigneeId);

    @Query("""
            select t from Task t
            where t.sprint.id = :sprintId
              and (:status is null or t.status = :status)
              and (:priority is null or t.priority = :priority)
              and (:assigneeUserId is null or (t.assignee is not null and t.assignee.userId = :assigneeUserId))
            order by t.id asc
            """)
    List<Task> findFilteredBySprint(
            @Param("sprintId") Long sprintId,
            @Param("status") TaskStatus status,
            @Param("priority") TaskPriority priority,
            @Param("assigneeUserId") String assigneeUserId);
}
