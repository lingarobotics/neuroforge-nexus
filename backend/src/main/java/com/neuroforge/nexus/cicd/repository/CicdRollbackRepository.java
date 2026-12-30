package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdRollback;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CicdRollbackRepository extends JpaRepository<CicdRollback, Long> {
    long countByProjectId(Long projectId);
    List<CicdRollback> findAllByProjectIdOrderByCreatedAtDesc(Long projectId);
}
