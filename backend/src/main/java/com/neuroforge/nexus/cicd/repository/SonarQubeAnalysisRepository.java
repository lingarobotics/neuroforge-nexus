package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGateStatus;
import com.neuroforge.nexus.cicd.domain.SonarQubeAnalysis;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SonarQubeAnalysisRepository extends JpaRepository<SonarQubeAnalysis, Long> {
    interface GateCount {
        QualityGateStatus getStatus();
        long getTotal();
    }

    @Query("""
            select s.qualityGateStatus as status, count(s) as total
            from SonarQubeAnalysis s where s.association.project.id = :projectId
            group by s.qualityGateStatus
            """)
    List<GateCount> countByQualityGate(Long projectId);

    List<SonarQubeAnalysis> findAllByBuildAttemptIdOrderByIdDesc(Long buildAttemptId);
    List<SonarQubeAnalysis> findAllByAssociationIdOrderByIdDesc(Long associationId);
    List<SonarQubeAnalysis> findAllByAssociationProjectIdOrderByIdDesc(Long projectId);
    List<SonarQubeAnalysis> findAllByCeTaskId(String ceTaskId);
    Optional<SonarQubeAnalysis> findByBuildAttemptIdAndEvidenceServerIdIsNotNull(Long attempt);
    Optional<SonarQubeAnalysis> findByCodeAnalysisRunIdAndEvidenceServerIdIsNotNull(Long run);
    Optional<SonarQubeAnalysis> findByEvidenceServerIdAndCeTaskId(Long server, String task);
}
