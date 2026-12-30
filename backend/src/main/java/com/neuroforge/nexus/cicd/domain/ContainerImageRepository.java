package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.AssociationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DiscoveryMode;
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
@Table(name = "container_image_repositories", uniqueConstraints = {
        @UniqueConstraint(name = "uq_container_repo", columnNames = {
                "registry_connection_id", "image_repository", "project_id"
        })
})
public class ContainerImageRepository {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "registry_connection_id", nullable = false)
    public ProviderConnection registryConnection;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @ManyToOne
    @JoinColumn(name = "repository_integration_id")
    public RepositoryIntegration repositoryIntegration;

    @Column(name = "image_repository", nullable = false, length = 500)
    public String imageRepository;

    @Enumerated(EnumType.STRING)
    @Column(name = "discovery_mode", nullable = false, length = 30)
    public DiscoveryMode discoveryMode = DiscoveryMode.AUTOMATIC;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    public AssociationStatus status = AssociationStatus.ACTIVE;

    @ManyToOne(optional = false)
    @JoinColumn(name = "associated_by", nullable = false)
    public UserAccount associatedBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
