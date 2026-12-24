package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProviderConnectionRepository extends JpaRepository<ProviderConnection, Long> {
    Optional<ProviderConnection> findByName(String name);
    List<ProviderConnection> findAllByOrderByIdAsc();
    List<ProviderConnection> findAllByProviderTypeOrderByIdAsc(ProviderType providerType);
    List<ProviderConnection> findAllByProviderTypeAndStatusOrderByIdAsc(ProviderType providerType, ConnectionStatus status);
}
