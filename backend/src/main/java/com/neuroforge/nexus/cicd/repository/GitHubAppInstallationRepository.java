package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdEnums.GitHubInstallationStatus;
import com.neuroforge.nexus.cicd.domain.GitHubAppInstallation;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GitHubAppInstallationRepository extends JpaRepository<GitHubAppInstallation, Long> {
    Optional<GitHubAppInstallation> findByStateToken(String stateToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM GitHubAppInstallation g WHERE g.stateToken = :stateToken")
    Optional<GitHubAppInstallation> findByStateTokenForUpdate(@Param("stateToken") String stateToken);

    Optional<GitHubAppInstallation> findByInstallationId(Long installationId);
    List<GitHubAppInstallation> findAllByOrderByIdDesc();
    List<GitHubAppInstallation> findAllByLifecycleStatusOrderByIdDesc(GitHubInstallationStatus status);
}
