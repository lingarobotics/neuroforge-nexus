package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.StageStatus;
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

@Entity
@Table(name = "cicd_pipeline_stages")
public class CicdPipelineStage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "build_attempt_id", nullable = false)
    public CicdBuildAttempt buildAttempt;

    @Column(name = "stage_name", nullable = false, length = 150)
    public String stageName;

    @Column(name = "stage_order", nullable = false)
    public Integer stageOrder = 0;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    public StageStatus status = StageStatus.PENDING;

    @Column(name = "started_at")
    public LocalDateTime startedAt;

    @Column(name = "completed_at")
    public LocalDateTime completedAt;

    @Column(name = "duration_seconds")
    public Long durationSeconds;

    @Column(name = "error_message", columnDefinition = "text")
    public String errorMessage;
}
