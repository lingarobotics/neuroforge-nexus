package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryProviderType;
import com.neuroforge.nexus.cicd.domain.CicdEnums.RepositoryStatus;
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
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "repository_integrations", uniqueConstraints = {
        @UniqueConstraint(name = "uq_repo_integration_ext", columnNames = {"provider_type", "external_repo_id"})
})
public class RepositoryIntegration {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_type", nullable = false, length = 30)
    public RepositoryProviderType providerType;

    @ManyToOne
    @JoinColumn(name = "github_installation_id")
    public GitHubAppInstallation githubInstallation;

    @Column(name = "external_repo_id", nullable = false, length = 128)
    public String externalRepoId;

    @Column(name = "owner_name", nullable = false, length = 255)
    public String ownerName;

    @Column(name = "repo_name", nullable = false, length = 255)
    public String repoName;

    @Column(name = "full_name", nullable = false, length = 512)
    public String fullName;

    @Column(name = "html_url", nullable = false, length = 500)
    public String htmlUrl;

    @Column(name = "default_branch", length = 200)
    public String defaultBranch;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    public RepositoryStatus status = RepositoryStatus.ACTIVE;

    @ManyToOne(optional = false)
    @JoinColumn(name = "registered_by", nullable = false)
    public UserAccount registeredBy;

    @ManyToOne(optional = false)
    @JoinColumn(name = "responsible_employee_id", nullable = false)
    public UserAccount responsibleEmployee;

    @ManyToOne(optional = false)
    @JoinColumn(name = "pm_owner_id", nullable = false)
    public UserAccount pmOwner;

    @ManyToOne
    @JoinColumn(name = "admin_supervisor_id")
    public UserAccount adminSupervisor;

    @Column(name = "last_reconciled_at")
    public LocalDateTime lastReconciledAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
