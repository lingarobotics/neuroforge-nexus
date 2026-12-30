package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ImageAvailabilityStatus;
import com.neuroforge.nexus.domain.Project;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "container_images", uniqueConstraints = {
        @UniqueConstraint(name = "uq_container_image_digest", columnNames = {"image_repository_id", "digest"})
})
public class ContainerImage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public LocalDateTime manifestVerifiedAt;

    @ManyToOne(optional = false)
    @JoinColumn(name = "image_repository_id", nullable = false)
    public ContainerImageRepository imageRepository;

    @ManyToOne
    @JoinColumn(name = "build_attempt_id")
    public CicdBuildAttempt buildAttempt;

    @ManyToOne
    @JoinColumn(name = "pipeline_id")
    public PipelineConfiguration pipeline;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @Column(nullable = false, length = 128)
    public String digest;

    @Column(length = 255)
    public String tag;

    @Column(name = "media_type", length = 255)
    public String mediaType;

    @Column(name = "size_bytes")
    public Long sizeBytes;

    @Column(length = 100)
    public String os;

    @Column(length = 100)
    public String architecture;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    public Map<String, Object> labels;

    @Column(name = "digest_verified", nullable = false)
    public boolean digestVerified = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "availability_status", nullable = false, length = 30)
    public ImageAvailabilityStatus availabilityStatus = ImageAvailabilityStatus.AVAILABLE;

    @Column(name = "published_at")
    public LocalDateTime publishedAt;

    public enum RetentionStatus {
        PROTECTED, POLICY_CONFIRMED, UNKNOWN, AT_RISK, EXPIRED, MISSING
    }

    @CreationTimestamp
    @Column(name = "discovered_at", nullable = false, updatable = false)
    public LocalDateTime discoveredAt;

    @Column(name = "last_registry_verified_at")
    public Instant lastRegistryVerifiedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "retention_status", nullable = false, length = 32)
    public RetentionStatus retentionStatus = RetentionStatus.UNKNOWN;

    @Column(name = "retention_policy_reference", length = 255)
    public String retentionPolicyReference;

    @Column(name = "retention_verified_at")
    public Instant retentionVerifiedAt;

    @Column(name = "protected_until")
    public Instant protectedUntil;
}
