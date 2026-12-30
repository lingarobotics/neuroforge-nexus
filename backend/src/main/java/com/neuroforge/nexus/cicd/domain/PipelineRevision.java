package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.PipelineApprovalStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGatePolicy;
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
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "pipeline_revisions")
public class PipelineRevision {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "pipeline_id", nullable = false)
    public PipelineConfiguration pipeline;

    @Column(name = "revision_number", nullable = false)
    public Integer revisionNumber;

    @Column(nullable = false, length = 255)
    public String branch;

    @Column(name = "workflow_or_job_identifier", nullable = false, length = 500)
    public String workflowOrJobIdentifier;

    @Column(name = "folder_path", length = 500)
    public String folderPath;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_schema", columnDefinition = "jsonb")
    public Map<String, Object> inputSchema;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "default_parameters", columnDefinition = "jsonb")
    public Map<String, Object> defaultParameters;

    @Enumerated(EnumType.STRING)
    @Column(name = "quality_gate_policy", nullable = false, length = 40)
    public QualityGatePolicy qualityGatePolicy;

    @ManyToOne(optional = false)
    @JoinColumn(name = "changed_by", nullable = false)
    public UserAccount changedBy;

    @Column(name = "change_summary", length = 500)
    public String changeSummary;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 30)
    public PipelineApprovalStatus approvalStatus;

    @ManyToOne
    @JoinColumn(name = "approved_by")
    public UserAccount approvedBy;

    @Column(name = "approved_at")
    public LocalDateTime approvedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;
}
