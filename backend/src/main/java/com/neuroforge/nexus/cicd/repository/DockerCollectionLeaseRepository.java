package com.neuroforge.nexus.cicd.repository;

import com.neuroforge.nexus.cicd.domain.DockerCollectionLease;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DockerCollectionLeaseRepository extends JpaRepository<DockerCollectionLease, DockerCollectionLease.LeaseId> {
    List<DockerCollectionLease> findByNextDueAtBefore(Instant now);
}
