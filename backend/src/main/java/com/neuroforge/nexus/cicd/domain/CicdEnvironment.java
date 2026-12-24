package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.DeploymentMechanism;
import com.neuroforge.nexus.cicd.domain.CicdEnums.EnvironmentName;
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
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "cicd_environments", uniqueConstraints = {
        @UniqueConstraint(name = "uq_cicd_env_project_name", columnNames = {"project_id", "name"})
})
public class CicdEnvironment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    public EnvironmentName name;

    @Column(name = "deployment_target_url", length = 500)
    public String deploymentTargetUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "deployment_mechanism", nullable = false, length = 40)
    public DeploymentMechanism deploymentMechanism = DeploymentMechanism.PIPELINE_DISPATCH;

    @Column(name = "requires_approval", nullable = false)
    public boolean requiresApproval = false;

    @Column(name = "requires_provider_protection", nullable = false)
    public boolean requiresProviderProtection = false;

    @Column(name = "enforce_quality_gate", nullable = false)
    public boolean enforceQualityGate = true;

    @Column(nullable = false)
    public boolean active = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
