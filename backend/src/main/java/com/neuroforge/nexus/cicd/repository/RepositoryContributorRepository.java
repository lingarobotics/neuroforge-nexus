package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.RepositoryContributor;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RepositoryContributorRepository extends JpaRepository<RepositoryContributor, Long> {
    List<RepositoryContributor> findAllByRepositoryIntegrationIdAndEndedAtIsNullOrderByAssignedAtAsc(
            Long repositoryIntegrationId);
    Optional<RepositoryContributor> findByRepositoryIntegrationIdAndUserIdAndEndedAtIsNull(
            Long repositoryIntegrationId, Long userId);
    boolean existsByRepositoryIntegrationIdAndUserIdAndEndedAtIsNull(
            Long repositoryIntegrationId, Long userId);
}
