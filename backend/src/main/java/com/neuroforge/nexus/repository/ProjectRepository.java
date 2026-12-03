package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.Project;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProjectRepository extends JpaRepository<Project, Long> {
    List<Project> findAllByOrderByIdAsc();

    @Query("""
            select distinct p from Project p
            left join ProjectMembership m on m.project = p and m.endedAt is null
            where p.owner.id = :userId or m.user.id = :userId
            order by p.id asc
            """)
    List<Project> findAccessibleProjectsForManager(@Param("userId") Long userId);
}
