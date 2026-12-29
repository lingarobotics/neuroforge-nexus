package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.AnalysisLifecycleStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGateStatus;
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
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "sonarqube_analyses")
public class SonarQubeAnalysis {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long evidenceServerId;

    @ManyToOne(optional = false)
    @JoinColumn(name = "association_id", nullable = false)
    public SonarQubeProjectAssociation association;

    @ManyToOne
    @JoinColumn(name = "build_attempt_id")
    public CicdBuildAttempt buildAttempt;

    @ManyToOne
    @JoinColumn(name = "code_analysis_run_id")
    public CodeAnalysisRun codeAnalysisRun;

    @Column(name = "trigger_source", nullable = false, length = 30)
    public String triggerSource = "CICD_BUILD";

    @Column(name = "ce_task_id", length = 128)
    public String ceTaskId;

    @Column(name = "analysis_id", length = 128)
    public String analysisId;

    @Enumerated(EnumType.STRING)
    @Column(name = "lifecycle_status", nullable = false, length = 30)
    public AnalysisLifecycleStatus lifecycleStatus = AnalysisLifecycleStatus.NOT_STARTED;

    @Enumerated(EnumType.STRING)
    @Column(name = "quality_gate_status", nullable = false, length = 30)
    public QualityGateStatus qualityGateStatus = QualityGateStatus.UNKNOWN;

    public Integer bugs;
    public Integer vulnerabilities;

    @Column(name = "code_smells")
    public Integer codeSmells;

    @Column(precision = 6, scale = 2)
    public BigDecimal coverage;

    @Column(name = "duplicated_lines_density", precision = 6, scale = 2)
    public BigDecimal duplicatedLinesDensity;

    @Column(name = "maintainability_rating", length = 20)
    public String maintainabilityRating;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_metrics", columnDefinition = "jsonb")
    public Map<String, Object> rawMetrics;

    @Column(name = "error_message", columnDefinition = "text")
    public String errorMessage;

    @Column(name = "analyzed_at")
    public LocalDateTime analyzedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
