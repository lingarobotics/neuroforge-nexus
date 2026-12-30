package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdEnums.AssociationStatus;
import com.neuroforge.nexus.cicd.domain.SonarQubeProjectAssociation;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SonarQubeProjectAssociationRepository extends JpaRepository<SonarQubeProjectAssociation, Long> {
    List<SonarQubeProjectAssociation> findAllByConnectionIdAndStatus(
            Long connectionId, AssociationStatus status);
    List<SonarQubeProjectAssociation> findAllByProjectIdOrderByIdAsc(Long projectId);
    List<SonarQubeProjectAssociation> findAllByRepositoryIntegrationIdOrderByIdAsc(Long repositoryIntegrationId);
    Optional<SonarQubeProjectAssociation> findByConnectionIdAndSonarProjectKeyAndRepositoryIntegrationId(
            Long connectionId, String sonarProjectKey, Long repositoryIntegrationId);
}
