package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdDeployment;
import com.neuroforge.nexus.cicd.domain.CicdEnums.EnvironmentName;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CicdDeploymentRepository extends JpaRepository<CicdDeployment, Long> {
    interface EnvironmentCount {
        EnvironmentName getEnvironmentName();
        long getTotal();
    }

    @Query("""
            select d.environment.name as environmentName, count(d) as total
            from CicdDeployment d where d.project.id = :projectId
            group by d.environment.name order by max(d.id) desc
            """)
    List<EnvironmentCount> countByEnvironment(Long projectId);

    List<CicdDeployment> findAllByProjectIdOrderByIdDesc(Long projectId);
    List<CicdDeployment> findAllByEnvironmentIdOrderByIdDesc(Long environmentId);
}
