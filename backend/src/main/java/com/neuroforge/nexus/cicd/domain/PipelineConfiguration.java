package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.DiscoveryMode;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import com.neuroforge.nexus.cicd.domain.CicdEnums.PipelineApprovalStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGatePolicy;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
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
@Table(name = "pipeline_configurations")
public class PipelineConfiguration {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @ManyToOne(optional = false)
    @JoinColumn(name = "repository_integration_id", nullable = false)
    public RepositoryIntegration repositoryIntegration;

    @Column(nullable = false, length = 200)
    public String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "execution_provider", nullable = false, length = 30)
    public ExecutionProvider executionProvider;

    @ManyToOne
    @JoinColumn(name = "provider_connection_id")
    public ProviderConnection providerConnection;

    @Column(name = "workflow_or_job_identifier", nullable = false, length = 500)
    public String workflowOrJobIdentifier;

    @Enumerated(EnumType.STRING)
    @Column(name = "discovery_mode", nullable = false, length = 30)
    public DiscoveryMode discoveryMode = DiscoveryMode.AUTOMATIC;

    @Column(nullable = false, length = 255)
    public String branch;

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
    public QualityGatePolicy qualityGatePolicy = QualityGatePolicy.WARN_ONLY;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sonarqube_association_id")
    public SonarQubeProjectAssociation sonarqubeAssociation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "image_repository_id")
    public ContainerImageRepository imageRepository;

    @Column(name = "revision_number", nullable = false)
    public Integer revisionNumber = 1;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 30)
    public PipelineApprovalStatus approvalStatus = PipelineApprovalStatus.DRAFT;

    @Column(nullable = false)
    public boolean enabled = false;

    @ManyToOne(optional = false)
    @JoinColumn(name = "configured_by", nullable = false)
    public UserAccount configuredBy;

    @ManyToOne
    @JoinColumn(name = "approved_by")
    public UserAccount approvedBy;

    @Column(name = "approved_at")
    public LocalDateTime approvedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
