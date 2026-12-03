package com.neuroforge.nexus.repository;

import com.neuroforge.nexus.domain.ResignationRequest;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ResignationRequestRepository extends JpaRepository<ResignationRequest, Long> {
    boolean existsByEmployeeIdAndStatus(Long employeeId, String status);

    Optional<ResignationRequest> findFirstByEmployeeIdAndStatusOrderByReviewedAtDesc(Long employeeId, String status);

    @EntityGraph(attributePaths = {"employee", "reviewedBy"})
    List<ResignationRequest> findAllByStatusOrderByRequestedAtAsc(String status);

    @EntityGraph(attributePaths = {"employee", "reviewedBy"})
    List<ResignationRequest> findAllByEmployeeIdOrderByRequestedAtDesc(Long employeeId);

    @EntityGraph(attributePaths = {"employee", "reviewedBy"})
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from ResignationRequest request where request.id = :id")
    Optional<ResignationRequest> findByIdForUpdate(@Param("id") Long id);
}
