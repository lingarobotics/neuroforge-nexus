package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ApprovalDecision;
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
@Table(name = "deployment_approvals")
public class DeploymentApproval {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "deployment_id", nullable = false)
    public CicdDeployment deployment;

    @ManyToOne
    @JoinColumn(name = "approver_id")
    public UserAccount approver;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    public ApprovalDecision decision = ApprovalDecision.PENDING;

    @Column(name = "provider_protection_verified", nullable = false)
    public boolean providerProtectionVerified = false;

    @Column(columnDefinition = "text")
    public String comment;

    @Column(name = "expires_at", nullable = false)
    public LocalDateTime expiresAt;

    @Column(name = "decided_at")
    public LocalDateTime decidedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;
}
