package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "docker_collection_leases")
@IdClass(DockerCollectionLease.LeaseId.class)
public class DockerCollectionLease {
    @Id
    @Column(name = "engine_connection_id", nullable = false)
    public Long engineConnectionId;

    @Id
    @Column(name = "collection_type", nullable = false, length = 32)
    public String collectionType;

    @Column(name = "lease_owner", length = 128)
    public String leaseOwner;

    @Column(name = "lease_until")
    public Instant leaseUntil;

    @Column(name = "lease_generation", nullable = false)
    public long leaseGeneration = 1L;

    @Column(name = "next_due_at", nullable = false)
    public Instant nextDueAt = Instant.now();

    public static class LeaseId implements Serializable {
        public Long engineConnectionId;
        public String collectionType;

        public LeaseId() {}
        public LeaseId(Long engineConnectionId, String collectionType) {
            this.engineConnectionId = engineConnectionId;
            this.collectionType = collectionType;
        }
        @Override public boolean equals(Object o) {
            return o instanceof LeaseId other && Objects.equals(engineConnectionId, other.engineConnectionId)
                    && Objects.equals(collectionType, other.collectionType);
        }
        @Override public int hashCode() { return Objects.hash(engineConnectionId, collectionType); }
    }
}
