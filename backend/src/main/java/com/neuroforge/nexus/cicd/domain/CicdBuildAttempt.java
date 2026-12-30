package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DispatchStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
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
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "cicd_build_attempts", uniqueConstraints = {
        @UniqueConstraint(name = "uq_build_attempt_num", columnNames = {"build_id", "attempt_number"})
})
public class CicdBuildAttempt {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @JdbcTypeCode(SqlTypes.JSON)
    public Map<String, Object> evidenceContext;
    public LocalDateTime evidenceUntil;
    public boolean sonarEvidenceClosed;
    public boolean ociEvidenceClosed;

    @ManyToOne(optional = false)
    @JoinColumn(name = "build_id", nullable = false)
    public CicdBuild build;

    @ManyToOne(optional = false)
    @JoinColumn(name = "pipeline_id", nullable = false)
    public PipelineConfiguration pipeline;

    @Column(name = "attempt_number", nullable = false)
    public Integer attemptNumber;

    @Column(name = "correlation_uuid", nullable = false, unique = true, length = 64)
    public String correlationUuid;

    @Enumerated(EnumType.STRING)
    @Column(name = "execution_provider", nullable = false, length = 30)
    public ExecutionProvider executionProvider;

    @Column(name = "github_run_id")
    public Long githubRunId;

    @Column(name = "github_run_attempt")
    public Integer githubRunAttempt;

    @Column(name = "jenkins_queue_id")
    public Long jenkinsQueueId;

    @Column(name = "jenkins_build_number")
    public Integer jenkinsBuildNumber;

    @Column(name = "jenkins_job_url", length = 1000)
    public String jenkinsJobUrl;

    @Column(name = "provider_execution_url", length = 1000)
    public String providerExecutionUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "dispatch_status", nullable = false, length = 40)
    public DispatchStatus dispatchStatus = DispatchStatus.PENDING_DISPATCH;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    public BuildStatus status = BuildStatus.QUEUED;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_parameters", columnDefinition = "jsonb")
    public Map<String, Object> inputParameters;

    @Column(name = "failure_reason", columnDefinition = "text")
    public String failureReason;

    @Column(name = "started_at")
    public LocalDateTime startedAt;

    @Column(name = "completed_at")
    public LocalDateTime completedAt;

    @Column(name = "duration_seconds")
    public Long durationSeconds;

    @ManyToOne(optional = false)
    @JoinColumn(name = "triggered_by", nullable = false)
    public UserAccount triggeredBy;

    @ManyToOne
    @JoinColumn(name = "recovered_by")
    public UserAccount recoveredBy;

    @Column(name = "recovered_at")
    public LocalDateTime recoveredAt;

    @Column(name = "last_reconciled_at")
    public LocalDateTime lastReconciledAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
