package com.neuroforge.nexus.cicd.service;

import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import com.neuroforge.nexus.cicd.domain.CicdEnums.QualityGateStatus;
import com.neuroforge.nexus.cicd.repository.CicdBuildRepository;
import com.neuroforge.nexus.cicd.repository.CicdDeploymentRepository;
import com.neuroforge.nexus.cicd.repository.CicdReleaseRepository;
import com.neuroforge.nexus.cicd.repository.CicdRollbackRepository;
import com.neuroforge.nexus.cicd.repository.ContainerImageRepositoryJpa;
import com.neuroforge.nexus.cicd.repository.PipelineConfigurationRepository;
import com.neuroforge.nexus.cicd.repository.SonarQubeAnalysisRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.domain.UserAccount;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes real-time CI/CD dashboard metrics exclusively from persisted records.
 * Never returns hardcoded or illustrative values.
 */
@Service
public class CicdDashboardService {
    private final PipelineConfigurationRepository pipelines;
    private final CicdBuildRepository builds;
    private final SonarQubeAnalysisRepository sonarAnalyses;
    private final ContainerImageRepositoryJpa images;
    private final CicdDeploymentRepository deployments;
    private final CicdReleaseRepository releases;
    private final CicdRollbackRepository rollbacks;
    private final CicdAccessService access;

    public CicdDashboardService(
            PipelineConfigurationRepository pipelines,
            CicdBuildRepository builds,
            SonarQubeAnalysisRepository sonarAnalyses,
            ContainerImageRepositoryJpa images,
            CicdDeploymentRepository deployments,
            CicdReleaseRepository releases,
            CicdRollbackRepository rollbacks,
            CicdAccessService access) {
        this.pipelines = pipelines;
        this.builds = builds;
        this.sonarAnalyses = sonarAnalyses;
        this.images = images;
        this.deployments = deployments;
        this.releases = releases;
        this.rollbacks = rollbacks;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public DashboardSummary getProjectDashboard(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);

        long totalPipelines = pipelines.countByProjectId(projectId);
        long activePipelines = pipelines.countByProjectIdAndEnabledTrue(projectId);
        Map<BuildStatus, Long> statusCounts = new EnumMap<>(BuildStatus.class);
        Map<String, Long> providerBuildCounts = new LinkedHashMap<>();
        for (ExecutionProvider provider : ExecutionProvider.values()) {
            providerBuildCounts.put(provider.name(), 0L);
        }
        long totalBuilds = 0;
        for (var row : builds.countByStatusAndProvider(projectId)) {
            totalBuilds += row.getTotal();
            statusCounts.merge(row.getStatus(), row.getTotal(), Long::sum);
            providerBuildCounts.merge(row.getProvider().name(), row.getTotal(), Long::sum);
        }
        long succeededBuilds = statusCounts.getOrDefault(BuildStatus.SUCCEEDED, 0L);
        double successRate = totalBuilds == 0 ? 0.0 : (succeededBuilds * 100.0) / totalBuilds;
        double avgDuration = builds.averageLatestDuration(projectId).orElse(0.0);

        Map<String, Long> qualityGateCounts = new LinkedHashMap<>();
        for (QualityGateStatus gate : QualityGateStatus.values()) {
            qualityGateCounts.put(gate.name(), 0L);
        }
        for (var row : sonarAnalyses.countByQualityGate(projectId)) {
            qualityGateCounts.put(row.getStatus().name(), row.getTotal());
        }

        Map<String, Long> environmentDeployCounts = new LinkedHashMap<>();
        long deploymentCount = 0;
        for (var row : deployments.countByEnvironment(projectId)) {
            deploymentCount += row.getTotal();
            environmentDeployCounts.put(row.getEnvironmentName().name(), row.getTotal());
        }

        return new DashboardSummary(
                projectId,
                totalPipelines,
                activePipelines,
                totalBuilds,
                succeededBuilds,
                statusCounts.getOrDefault(BuildStatus.FAILED, 0L),
                statusCounts.getOrDefault(BuildStatus.QUEUED, 0L)
                        + statusCounts.getOrDefault(BuildStatus.IN_PROGRESS, 0L),
                statusCounts.getOrDefault(BuildStatus.OUTCOME_UNKNOWN, 0L),
                Math.round(successRate * 100.0) / 100.0,
                Math.round(avgDuration * 100.0) / 100.0,
                providerBuildCounts,
                qualityGateCounts,
                images.countByProjectId(projectId),
                deploymentCount,
                environmentDeployCounts,
                releases.countByProjectId(projectId),
                rollbacks.countByProjectId(projectId)
        );
    }

    public record DashboardSummary(
            Long projectId,
            long totalPipelines,
            long activePipelines,
            long totalBuilds,
            long successfulBuilds,
            long failedBuilds,
            long inProgressBuilds,
            long unknownOutcomeBuilds,
            double pipelineSuccessRatePercent,
            double averageBuildDurationSeconds,
            Map<String, Long> providerExecutionCounts,
            Map<String, Long> qualityGateSummary,
            long containerImagesCount,
            long deploymentsCount,
            Map<String, Long> environmentDeploymentCounts,
            long releasesCount,
            long rollbacksCount) {
    }
}
