package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdEnums.EnvironmentName;
import com.neuroforge.nexus.cicd.domain.CicdEnvironment;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CicdEnvironmentRepository extends JpaRepository<CicdEnvironment, Long> {
    List<CicdEnvironment> findAllByProjectIdOrderByIdAsc(Long projectId);
    Optional<CicdEnvironment> findByProjectIdAndName(Long projectId, EnvironmentName name);
}
