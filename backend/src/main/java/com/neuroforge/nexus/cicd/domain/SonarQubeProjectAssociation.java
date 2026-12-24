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
@Table(name = "sonarqube_project_associations", uniqueConstraints = {
        @UniqueConstraint(name = "uq_sonar_assoc", columnNames = {
                "connection_id", "sonar_project_key", "repository_integration_id"
        })
})
public class SonarQubeProjectAssociation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "connection_id", nullable = false)
    public ProviderConnection connection;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @ManyToOne(optional = false)
    @JoinColumn(name = "repository_integration_id", nullable = false)
    public RepositoryIntegration repositoryIntegration;

    @Column(name = "sonar_project_key", nullable = false, length = 255)
    public String sonarProjectKey;

    @Column(name = "sonar_project_name", nullable = false, length = 255)
    public String sonarProjectName;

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
