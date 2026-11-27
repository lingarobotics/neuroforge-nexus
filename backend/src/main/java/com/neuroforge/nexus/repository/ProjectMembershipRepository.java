package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.ProjectMembership;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectMembershipRepository extends JpaRepository<ProjectMembership, Long> {
    boolean existsByProjectIdAndUserIdAndEndedAtIsNull(Long projectId, Long userId);

    Optional<ProjectMembership> findByProjectIdAndUserIdAndEndedAtIsNull(Long projectId, Long userId);

    List<ProjectMembership> findAllByProjectIdAndEndedAtIsNullOrderByAssignedAtAsc(Long projectId);

    List<ProjectMembership> findAllByUserIdAndEndedAtIsNull(Long userId);
}
