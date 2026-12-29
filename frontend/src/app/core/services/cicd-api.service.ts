import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { ApiClientService } from './api-client.service';
import { ApiResponse } from '../../shared/models/api.model';
import { EmployeeSummaryDto } from '../../shared/models/auth.model';
import {
  BuildAttemptDto,
  BuildDto,
  BuildStatus,
  ContainerImageDto,
  ContainerImageRepoDto,
  DashboardSummary,
  DeploymentDto,
  DiscoveryMode,
  EnvironmentDto,
  ExecutionProvider,
  GitHubDiscoveredRepositoryDto,
  GitHubInstallationDto,
  PipelineDto,
  ProviderConnectionDto,
  ProviderType,
  QualityGatePolicy,
  ReleaseDto,
  RepositoryIntegrationDto,
  RollbackDto,
  SonarAnalysisDto,
  SonarAssociationDto
} from '../../shared/models/cicd.model';

@Injectable({
  providedIn: 'root'
})
export class CicdApiService {
  private readonly api = inject(ApiClientService);

  // Dashboard
  getDashboard(projectId: number): Observable<ApiResponse<DashboardSummary>> {
    return this.api.get<DashboardSummary>(`/cicd/projects/${projectId}/dashboard`);
  }

  // Connections
  listConnections(providerType?: ProviderType): Observable<ApiResponse<ProviderConnectionDto[]>> {
    const q = providerType ? `?providerType=${providerType}` : '';
    return this.api.get<ProviderConnectionDto[]>(`/cicd/connections${q}`);
  }

  registerConnection(body: {
    name: string;
    providerType: ProviderType;
    baseUrl: string;
    authType: string;
    usernameOrAppId?: string;
    secretCredential?: string;
    webhookSecret?: string;
    privateHost: boolean;
  }): Observable<ApiResponse<ProviderConnectionDto>> {
    return this.api.post<ProviderConnectionDto>('/cicd/connections', body);
  }

  approveConnection(connectionId: number, approvePrivateHost: boolean): Observable<ApiResponse<ProviderConnectionDto>> {
    return this.api.post<ProviderConnectionDto>(
      `/cicd/connections/${connectionId}/approve?approvePrivateHost=${approvePrivateHost}`,
      {}
    );
  }

  revokeConnection(connectionId: number): Observable<ApiResponse<ProviderConnectionDto>> {
    return this.api.post<ProviderConnectionDto>(`/cicd/connections/${connectionId}/revoke`, {});
  }

  checkConnectionHealth(connectionId: number): Observable<ApiResponse<ProviderConnectionDto>> {
    return this.api.post<ProviderConnectionDto>(`/cicd/connections/${connectionId}/health-check`, {});
  }

  testConnection(body: {providerType: ProviderType; baseUrl: string; authType: string;
      usernameOrAppId?: string; secretCredential: string; privateHost: boolean}) {
    return this.api.post<{healthy: boolean; message: string}>('/cicd/connections/test', body);
  }

  rotateSecret(id: number, secretCredential: string) {
    return this.api.post<ProviderConnectionDto>(`/cicd/connections/${id}/rotate-secret`, { secretCredential });
  }

  publications(projectId: number) {
    return this.api.get<import('../../shared/models/docker-engine.model').Publication[]>(
      `/cicd/projects/${projectId}/docker/publications`);
  }

  // GitHub App
  listGitHubInstallations(): Observable<ApiResponse<GitHubInstallationDto[]>> {
    return this.api.get<GitHubInstallationDto[]>('/cicd/github/installations');
  }

  initiateGitHubInstallation(connectionId: number): Observable<ApiResponse<{ installation: GitHubInstallationDto; installUrl: string; stateToken: string }>> {
    return this.api.post(`/cicd/github/installations/initiate?connectionId=${connectionId}`, {});
  }

  completeGitHubInstallationCallback(body: {
    stateToken: string;
    installationId: number;
    setupAction?: string | null;
  }): Observable<ApiResponse<GitHubInstallationDto>> {
    return this.api.post<GitHubInstallationDto>('/cicd/github/installations/callback', body);
  }

  approveGitHubInstallation(installationDbId: number): Observable<ApiResponse<GitHubInstallationDto>> {
    return this.api.post<GitHubInstallationDto>(`/cicd/github/installations/${installationDbId}/approve`, {});
  }

  disconnectGitHubInstallation(installationDbId: number): Observable<ApiResponse<GitHubInstallationDto>> {
    return this.api.post<GitHubInstallationDto>(`/cicd/github/installations/${installationDbId}/disconnect`, {});
  }

  discoverGitHubInstallationRepositories(
    installationDbId: number
  ): Observable<ApiResponse<GitHubDiscoveredRepositoryDto[]>> {
    return this.api.get<GitHubDiscoveredRepositoryDto[]>(
      `/cicd/github/installations/${installationDbId}/repositories`
    );
  }

  listEmployeeDirectory(): Observable<ApiResponse<EmployeeSummaryDto[]>> {
    return this.api.get<EmployeeSummaryDto[]>('/employees/directory');
  }

  // Repositories
  listProjectRepositories(projectId: number): Observable<ApiResponse<RepositoryIntegrationDto[]>> {
    return this.api.get<RepositoryIntegrationDto[]>(`/cicd/projects/${projectId}/repositories`);
  }

  registerRepository(
    projectId: number,
    body: {
      githubInstallationId?: number | null;
      externalRepoId: string;
      ownerName: string;
      repoName: string;
      htmlUrl: string;
      defaultBranch?: string;
      responsibleEmployeeUserId: string;
    }
  ): Observable<ApiResponse<RepositoryIntegrationDto>> {
    return this.api.post<RepositoryIntegrationDto>(`/cicd/projects/${projectId}/repositories`, body);
  }

  reconcileRepository(repositoryId: number): Observable<ApiResponse<RepositoryIntegrationDto>> {
    return this.api.post<RepositoryIntegrationDto>(`/cicd/repositories/${repositoryId}/reconcile`, {});
  }

  // Pipelines
  listPipelines(projectId: number): Observable<ApiResponse<PipelineDto[]>> {
    return this.api.get<PipelineDto[]>(`/cicd/projects/${projectId}/pipelines`);
  }

  createPipeline(
    projectId: number,
    body: {
      repositoryIntegrationId: number;
      name: string;
      executionProvider: ExecutionProvider;
      providerConnectionId?: number | null;
      workflowOrJobIdentifier: string;
      discoveryMode?: DiscoveryMode;
      branch: string;
      folderPath?: string;
      qualityGatePolicy?: QualityGatePolicy;
      sonarqubeAssociationId?: number | null;
      imageRepositoryId?: number | null;
    }
  ): Observable<ApiResponse<PipelineDto>> {
    return this.api.post<PipelineDto>(`/cicd/projects/${projectId}/pipelines`, body);
  }

  approvePipeline(pipelineId: number, enableImmediately = true): Observable<ApiResponse<PipelineDto>> {
    return this.api.post<PipelineDto>(`/cicd/pipelines/${pipelineId}/approve?enableImmediately=${enableImmediately}`, {});
  }

  togglePipeline(pipelineId: number, enabled: boolean): Observable<ApiResponse<PipelineDto>> {
    return this.api.post<PipelineDto>(`/cicd/pipelines/${pipelineId}/enabled?enabled=${enabled}`, {});
  }

  // Builds & Attempts
  listBuilds(projectId: number): Observable<ApiResponse<BuildDto[]>> {
    return this.api.get<BuildDto[]>(`/cicd/projects/${projectId}/builds`);
  }

  triggerBuild(pipelineId: number, branchOverride?: string): Observable<ApiResponse<BuildAttemptDto>> {
    return this.api.post<BuildAttemptDto>(`/cicd/pipelines/${pipelineId}/trigger`, { branchOverride });
  }

  listBuildAttempts(buildId: number): Observable<ApiResponse<BuildAttemptDto[]>> {
    return this.api.get<BuildAttemptDto[]>(`/cicd/builds/${buildId}/attempts`);
  }

  rerunBuild(buildId: number): Observable<ApiResponse<BuildAttemptDto>> {
    return this.api.post<BuildAttemptDto>(`/cicd/builds/${buildId}/rerun`, {});
  }

  cancelAttempt(attemptId: number): Observable<ApiResponse<BuildAttemptDto>> {
    return this.api.post<BuildAttemptDto>(`/cicd/attempts/${attemptId}/cancel`, {});
  }

  reconcileAttempt(attemptId: number): Observable<ApiResponse<BuildAttemptDto>> {
    return this.api.post<BuildAttemptDto>(`/cicd/attempts/${attemptId}/reconcile`, {});
  }

  recoverAttempt(attemptId: number, resolvedStatus: BuildStatus, resolutionNote: string): Observable<ApiResponse<BuildAttemptDto>> {
    return this.api.post<BuildAttemptDto>(`/cicd/attempts/${attemptId}/recover`, { resolvedStatus, resolutionNote });
  }

  // SonarQube
  listSonarAssociations(projectId: number): Observable<ApiResponse<SonarAssociationDto[]>> {
    return this.api.get<SonarAssociationDto[]>(`/cicd/projects/${projectId}/sonarqube/associations`);
  }

  associateSonarProject(
    projectId: number,
    body: {
      connectionId: number;
      repositoryIntegrationId: number;
      sonarProjectKey: string;
      sonarProjectName: string;
      discoveryMode: DiscoveryMode;
    }
  ): Observable<ApiResponse<SonarAssociationDto>> {
    return this.api.post<SonarAssociationDto>(`/cicd/projects/${projectId}/sonarqube/associations`, body);
  }

  listSonarAnalyses(projectId: number): Observable<ApiResponse<SonarAnalysisDto[]>> {
    return this.api.get<SonarAnalysisDto[]>(`/cicd/projects/${projectId}/sonarqube/analyses`);
  }

  refreshSonarAnalysis(analysisId: number): Observable<ApiResponse<SonarAnalysisDto>> {
    return this.api.post<SonarAnalysisDto>(`/cicd/sonarqube/analyses/${analysisId}/refresh`, {});
  }

  // Docker / OCI
  listImageRepositories(projectId: number): Observable<ApiResponse<ContainerImageRepoDto[]>> {
    return this.api.get<ContainerImageRepoDto[]>(`/cicd/projects/${projectId}/docker/repositories`);
  }

  associateImageRepository(
    projectId: number,
    body: {
      registryConnectionId: number;
      repositoryIntegrationId?: number | null;
      imageRepository: string;
      discoveryMode: DiscoveryMode;
    }
  ): Observable<ApiResponse<ContainerImageRepoDto>> {
    return this.api.post<ContainerImageRepoDto>(`/cicd/projects/${projectId}/docker/repositories`, body);
  }

  listImages(projectId: number): Observable<ApiResponse<ContainerImageDto[]>> {
    return this.api.get<ContainerImageDto[]>(`/cicd/projects/${projectId}/docker/images`);
  }

  discoverImages(imageRepositoryId: number): Observable<ApiResponse<ContainerImageDto[]>> {
    return this.api.post<ContainerImageDto[]>(`/cicd/docker/repositories/${imageRepositoryId}/discover`, {});
  }

  // Environments, Deployments, Releases, Rollbacks
  listEnvironments(projectId: number): Observable<ApiResponse<EnvironmentDto[]>> {
    return this.api.get<EnvironmentDto[]>(`/cicd/projects/${projectId}/environments`);
  }

  listDeployments(projectId: number): Observable<ApiResponse<DeploymentDto[]>> {
    return this.api.get<DeploymentDto[]>(`/cicd/projects/${projectId}/deployments`);
  }

  initiateDeployment(body: {
    environmentId: number;
    buildAttemptId: number;
    containerImageId?: number | null;
    versionLabel: string;
  }): Observable<ApiResponse<DeploymentDto>> {
    return this.api.post<DeploymentDto>('/cicd/deployments', body);
  }

  decideApproval(
    deploymentId: number,
    body: { approved: boolean; providerProtectionVerified: boolean; comment?: string }
  ): Observable<ApiResponse<DeploymentDto>> {
    return this.api.post<DeploymentDto>(`/cicd/deployments/${deploymentId}/approval-decision`, body);
  }

  verifyDeployment(
    deploymentId: number,
    body: {
      executionSucceeded: boolean;
      reportedDeployedDigest?: string;
      providerExecutionId?: string;
      releaseNotes?: string;
    }
  ): Observable<ApiResponse<{ deployment: DeploymentDto; release: ReleaseDto }>> {
    return this.api.post(`/cicd/deployments/${deploymentId}/verify`, body);
  }

  listReleases(projectId: number): Observable<ApiResponse<ReleaseDto[]>> {
    return this.api.get<ReleaseDto[]>(`/cicd/projects/${projectId}/releases`);
  }

  listRollbacks(projectId: number): Observable<ApiResponse<RollbackDto[]>> {
    return this.api.get<RollbackDto[]>(`/cicd/projects/${projectId}/rollbacks`);
  }

  initiateRollback(body: {
    failedDeploymentId: number;
    targetReleaseId: number;
    reason: string;
  }): Observable<ApiResponse<RollbackDto>> {
    return this.api.post<RollbackDto>('/cicd/rollbacks', body);
  }

  verifyRollback(
    rollbackId: number,
    body: { restorationSucceeded: boolean; verifiedRestoredDigest?: string; providerExecutionId?: string }
  ): Observable<ApiResponse<RollbackDto>> {
    return this.api.post<RollbackDto>(`/cicd/rollbacks/${rollbackId}/verify`, body);
  }
}
