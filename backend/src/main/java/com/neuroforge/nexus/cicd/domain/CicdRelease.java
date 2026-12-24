package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ReleaseStatus;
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

@Entity
@Table(name = "cicd_releases", uniqueConstraints = {
        @UniqueConstraint(name = "uq_cicd_release_project_version", columnNames = {"project_id", "version"})
})
public class CicdRelease {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @ManyToOne(optional = false)
    @JoinColumn(name = "pipeline_id", nullable = false)
    public PipelineConfiguration pipeline;

    @ManyToOne(optional = false)
    @JoinColumn(name = "build_id", nullable = false)
    public CicdBuild build;

    @ManyToOne(optional = false)
    @JoinColumn(name = "build_attempt_id", nullable = false)
    public CicdBuildAttempt buildAttempt;

    @ManyToOne
    @JoinColumn(name = "sonarqube_analysis_id")
    public SonarQubeAnalysis sonarqubeAnalysis;

    @ManyToOne
    @JoinColumn(name = "container_image_id")
    public ContainerImage containerImage;

    @ManyToOne(optional = false)
    @JoinColumn(name = "deployment_id", nullable = false)
    public CicdDeployment deployment;

    @Column(nullable = false, length = 100)
    public String version;

    @Column(name = "release_notes", columnDefinition = "text")
    public String releaseNotes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    public ReleaseStatus status = ReleaseStatus.RELEASED;

    @ManyToOne(optional = false)
    @JoinColumn(name = "released_by", nullable = false)
    public UserAccount releasedBy;

    @CreationTimestamp
    @Column(name = "released_at", nullable = false, updatable = false)
    public LocalDateTime releasedAt;
}
