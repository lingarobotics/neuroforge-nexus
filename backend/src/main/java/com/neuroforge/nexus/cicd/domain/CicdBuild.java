package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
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
@Table(name = "cicd_builds", uniqueConstraints = {
        @UniqueConstraint(name = "uq_cicd_builds_pipeline_num", columnNames = {"pipeline_id", "build_number"})
})
public class CicdBuild {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @ManyToOne(optional = false)
    @JoinColumn(name = "pipeline_id", nullable = false)
    public PipelineConfiguration pipeline;

    @Column(name = "build_number", nullable = false)
    public Integer buildNumber;

    @Column(nullable = false, length = 255)
    public String branch;

    @Column(name = "commit_sha", length = 64)
    public String commitSha;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    public BuildStatus status = BuildStatus.QUEUED;

    @ManyToOne(optional = false)
    @JoinColumn(name = "triggered_by", nullable = false)
    public UserAccount triggeredBy;

    @Column(name = "latest_attempt_id")
    public Long latestAttemptId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
