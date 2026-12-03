package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.AdminTransferRequest;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AdminTransferRequestRepository extends JpaRepository<AdminTransferRequest, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = "initiatedBy")
    @Query("select request from AdminTransferRequest request where request.tokenHash = :tokenHash")
    Optional<AdminTransferRequest> findByTokenHashWithInitiatedByForUpdate(
            @Param("tokenHash") String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from AdminTransferRequest request where request.tokenHash = :tokenHash")
    Optional<AdminTransferRequest> findByTokenHashForUpdate(
            @Param("tokenHash") String tokenHash);

    Optional<AdminTransferRequest> findFirstByStatusOrderByCreatedAtDesc(String status);

    Optional<AdminTransferRequest> findByTokenHash(String tokenHash);
}