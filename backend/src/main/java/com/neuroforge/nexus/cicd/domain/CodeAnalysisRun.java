package com.neuroforge.nexus.cicd.domain;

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
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "code_analysis_runs")
public class CodeAnalysisRun {
    public enum RunStatus {
        QUEUED, RUNNING, SUBMITTED, COMPLETED, FAILED, CANCELLED, TIMED_OUT
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long executionAttemptId;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @ManyToOne(optional = false)
    @JoinColumn(name = "association_id", nullable = false)
    public SonarQubeProjectAssociation association;

    @ManyToOne(optional = false)
    @JoinColumn(name = "repository_integration_id", nullable = false)
    public RepositoryIntegration repositoryIntegration;

    @Column(nullable = false, length = 255)
    public String branch;

    @Column(name = "commit_sha", length = 64)
    public String commitSha;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "analysis_config", columnDefinition = "jsonb")
    public Map<String, Object> analysisConfig;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    public RunStatus status = RunStatus.QUEUED;

    @Column(name = "runner_job_id", length = 128)
    public String runnerJobId;

    @Column(name = "ce_task_id", length = 128)
    public String ceTaskId;

    @Column(name = "analysis_id", length = 128)
    public String analysisId;

    @Column(name = "failure_category", length = 60)
    public String failureCategory;

    @Column(name = "failure_message", columnDefinition = "text")
    public String failureMessage;

    @ManyToOne(optional = false)
    @JoinColumn(name = "initiated_by", nullable = false)
    public UserAccount initiatedBy;

    @Column(name = "started_at")
    public LocalDateTime startedAt;

    @Column(name = "completed_at")
    public LocalDateTime completedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
