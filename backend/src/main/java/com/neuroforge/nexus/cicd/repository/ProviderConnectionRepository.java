package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ProviderConnectionRepository extends JpaRepository<ProviderConnection, Long> {
    // Lock the scalar ID first to avoid FOR UPDATE on outer joins to nullable account relations.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c.id from ProviderConnection c where c.id = :id and c.providerType = :type")
    Optional<Long> lockForChange(Long id, ProviderType type);

    Optional<ProviderConnection> findByName(String name);
    List<ProviderConnection> findAllByOrderByIdAsc();
    List<ProviderConnection> findAllByProviderTypeOrderByIdAsc(ProviderType providerType);
    List<ProviderConnection> findAllByProviderTypeAndStatusOrderByIdAsc(ProviderType providerType, ConnectionStatus status);
}
