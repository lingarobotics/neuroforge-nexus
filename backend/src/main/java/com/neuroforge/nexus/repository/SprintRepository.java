package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.Sprint;
import com.neuroforge.nexus.domain.SprintStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SprintRepository extends JpaRepository<Sprint, Long> {
    List<Sprint> findAllByProjectIdOrderByStartDateDescIdDesc(Long projectId);

    List<Sprint> findAllByProjectIdAndStatusOrderByStartDateDescIdDesc(Long projectId, SprintStatus status);

    List<Sprint> findAllByStatusOrderByStartDateDescIdDesc(SprintStatus status);

    long countByStatus(SprintStatus status);

    long countByProjectIdAndStatus(Long projectId, SprintStatus status);

    @Query("""
            select distinct s from Sprint s
            left join ProjectMembership m on m.project = s.project and m.endedAt is null
            where s.status = :status
              and (s.project.owner.id = :userId or m.user.id = :userId)
            order by s.startDate desc, s.id desc
            """)
    List<Sprint> findAccessibleByStatus(@Param("userId") Long userId, @Param("status") SprintStatus status);
}
