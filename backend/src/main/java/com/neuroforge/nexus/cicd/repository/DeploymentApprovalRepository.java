package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ApprovalDecision;
import com.neuroforge.nexus.cicd.domain.DeploymentApproval;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeploymentApprovalRepository extends JpaRepository<DeploymentApproval, Long> {
    List<DeploymentApproval> findAllByDeploymentIdOrderByIdDesc(Long deploymentId);
    List<DeploymentApproval> findAllByDeploymentIdAndDecision(Long deploymentId, ApprovalDecision decision);
}
