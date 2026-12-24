package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryProviderType;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RepositoryIntegrationRepository extends JpaRepository<RepositoryIntegration, Long> {
    List<RepositoryIntegration> findAllByProjectIdOrderByIdAsc(Long projectId);
    List<RepositoryIntegration> findAllByGithubInstallationId(Long installationId);
    Optional<RepositoryIntegration> findByProviderTypeAndExternalRepoId(
            RepositoryProviderType providerType, String externalRepoId);
    boolean existsByProviderTypeAndExternalRepoId(RepositoryProviderType providerType, String externalRepoId);
}
