package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.GitHubInstallationStatus;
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
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "github_app_installations")
public class GitHubAppInstallation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "connection_id", nullable = false)
    public ProviderConnection connection;

    @Column(name = "installation_id", unique = true)
    public Long installationId;

    @Column(name = "account_login", length = 255)
    public String accountLogin;

    @Column(name = "account_type", length = 50)
    public String accountType;

    @Column(name = "repository_selection", length = 30)
    public String repositorySelection;

    @Column(name = "state_token", nullable = false, unique = true, length = 128)
    public String stateToken;

    @Enumerated(EnumType.STRING)
    @Column(name = "lifecycle_status", nullable = false, length = 40)
    public GitHubInstallationStatus lifecycleStatus = GitHubInstallationStatus.INITIATED;

    @ManyToOne(optional = false)
    @JoinColumn(name = "initiated_by", nullable = false)
    public UserAccount initiatedBy;

    @ManyToOne
    @JoinColumn(name = "approved_by")
    public UserAccount approvedBy;

    @Column(name = "approved_at")
    public LocalDateTime approvedAt;

    @ManyToOne
    @JoinColumn(name = "revoked_by")
    public UserAccount revokedBy;

    @Column(name = "revoked_at")
    public LocalDateTime revokedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "permissions_snapshot", columnDefinition = "jsonb")
    public Map<String, Object> permissionsSnapshot;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
