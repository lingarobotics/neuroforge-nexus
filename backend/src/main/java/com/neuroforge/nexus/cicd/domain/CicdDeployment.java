package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.DeploymentStatus;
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
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "cicd_deployments")
public class CicdDeployment {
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
    @JoinColumn(name = "pipeline_id", nullable = false)
    public PipelineConfiguration pipeline;

    @ManyToOne(optional = false)
    @JoinColumn(name = "build_attempt_id", nullable = false)
    public CicdBuildAttempt buildAttempt;

    @ManyToOne
    @JoinColumn(name = "container_image_id")
    public ContainerImage containerImage;

    @Column(name = "intended_digest", length = 128)
    public String intendedDigest;

    @Column(name = "reported_deployed_digest", length = 128)
    public String reportedDeployedDigest;

    @Column(name = "digest_verified", nullable = false)
    public boolean digestVerified = false;

    @Column(name = "version_label", nullable = false, length = 100)
    public String versionLabel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    public DeploymentStatus status = DeploymentStatus.PENDING_APPROVAL;

    @Column(name = "provider_execution_id", length = 255)
    public String providerExecutionId;

    @Column(name = "provider_execution_url", length = 1000)
    public String providerExecutionUrl;

    @Column(name = "failure_reason", columnDefinition = "text")
    public String failureReason;

    @ManyToOne(optional = false)
    @JoinColumn(name = "initiated_by", nullable = false)
    public UserAccount initiatedBy;

    @Column(name = "deployed_at")
    public LocalDateTime deployedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
