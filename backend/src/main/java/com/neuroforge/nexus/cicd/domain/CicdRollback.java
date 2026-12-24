package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.RollbackStatus;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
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
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "cicd_rollbacks")
public class CicdRollback {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @ManyToOne(optional = false)
    @JoinColumn(name = "environment_id", nullable = false)
    public CicdEnvironment environment;

    @ManyToOne(optional = false)
    @JoinColumn(name = "failed_deployment_id", nullable = false)
    public CicdDeployment failedDeployment;

    @ManyToOne(optional = false)
    @JoinColumn(name = "target_release_id", nullable = false)
    public CicdRelease targetRelease;

    @ManyToOne(optional = false)
    @JoinColumn(name = "target_deployment_id", nullable = false)
    public CicdDeployment targetDeployment;

    @ManyToOne
    @JoinColumn(name = "restored_image_id")
    public ContainerImage restoredImage;

    @Column(name = "target_digest", length = 128)
    public String targetDigest;

    @Column(name = "verified_restored_digest", length = 128)
    public String verifiedRestoredDigest;

    @Column(name = "digest_verified", nullable = false)
    public boolean digestVerified = false;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    public RollbackStatus status = RollbackStatus.INITIATED;

    @Column(nullable = false, columnDefinition = "text")
    public String reason;

    @Column(name = "failure_reason", columnDefinition = "text")
    public String failureReason;

    @ManyToOne(optional = false)
    @JoinColumn(name = "initiated_by", nullable = false)
    public UserAccount initiatedBy;

    @ManyToOne
    @JoinColumn(name = "authorized_by")
    public UserAccount authorizedBy;

    @Column(name = "provider_execution_id", length = 255)
    public String providerExecutionId;

    @Column(name = "completed_at")
    public LocalDateTime completedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;
}
