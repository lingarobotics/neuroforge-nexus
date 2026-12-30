export type ProviderType = 'GITHUB_APP' | 'JENKINS' | 'SONARQUBE' | 'DOCKER_REGISTRY';
export type ConnectionStatus = 'PENDING_APPROVAL' | 'ACTIVE' | 'REVOKED' | 'UNAVAILABLE' | 'FAILED';
export type HealthStatus = 'HEALTHY' | 'UNHEALTHY' | 'UNKNOWN';
export type GitHubInstallationStatus =
  | 'INITIATED'
  | 'AUTHORIZED'
  | 'PENDING_APPROVAL'
  | 'APPROVED'
  | 'ACTIVE'
  | 'REVOKED'
  | 'SUSPENDED';
export type RepositoryStatus = 'ACTIVE' | 'UNAVAILABLE' | 'REVOKED' | 'TRANSFERRED';
export type ExecutionProvider = 'GITHUB_ACTIONS' | 'JENKINS';
export type DiscoveryMode = 'AUTOMATIC' | 'MANUAL_VERIFIED' | 'MANUAL_FALLBACK';
export type QualityGatePolicy = 'DISABLED' | 'WARN_ONLY' | 'BLOCK_ON_FAIL' | 'BLOCK_ON_FAIL_OR_ERROR';
export type PipelineApprovalStatus = 'DRAFT' | 'PENDING_APPROVAL' | 'APPROVED' | 'REJECTED';
export type DispatchStatus = 'PENDING_DISPATCH' | 'DISPATCHED' | 'DISPATCH_UNCERTAIN' | 'DISPATCH_FAILED';
export type BuildStatus = 'QUEUED' | 'IN_PROGRESS' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED' | 'OUTCOME_UNKNOWN';
export type QualityGateStatus = 'PASSED' | 'FAILED' | 'ERROR' | 'UNKNOWN';
export type EnvironmentName = 'DEVELOPMENT' | 'TESTING' | 'STAGING' | 'PRODUCTION';
export type DeploymentStatus =
  | 'PENDING_APPROVAL'
  | 'APPROVED'
  | 'IN_PROGRESS'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'UNVERIFIED'
  | 'CANCELLED'
  | 'ROLLED_BACK';
export type RollbackStatus = 'INITIATED' | 'IN_PROGRESS' | 'SUCCEEDED' | 'FAILED' | 'UNVERIFIED';

export interface ProviderConnectionDto {
  id: number;
  name: string;
  providerType: ProviderType;
  baseUrl: string;
  authType: string;
  usernameOrAppId?: string | null;
  privateHost: boolean;
  hostApproved: boolean;
  status: ConnectionStatus;
  lastHealthStatus: HealthStatus;
  lastHealthCheckedAt?: string | null;
  lastHealthMessage?: string | null;
  credentialRotatedAt?: string | null;
  createdAt: string;
}

export interface GitHubInstallationDto {
  id: number;
  connectionId: number;
  installationId?: number | null;
  accountLogin?: string | null;
  accountType?: string | null;
  repositorySelection?: string | null;
  lifecycleStatus: GitHubInstallationStatus;
  initiatedByUserId: string;
  approvedByUserId?: string | null;
  approvedAt?: string | null;
  createdAt: string;
}

export interface GitHubDiscoveredRepositoryDto {
  id: number;
  name: string;
  full_name: string;
  html_url: string;
  default_branch?: string | null;
  private?: boolean;
  owner?: { login?: string | null } | null;
}

export interface RepositoryIntegrationDto {
  id: number;
  projectId: number;
  providerType: 'GITHUB' | 'JENKINS_SCM';
  githubInstallationId?: number | null;
  externalRepoId: string;
  ownerName: string;
  repoName: string;
  fullName: string;
  htmlUrl: string;
  defaultBranch?: string | null;
  status: RepositoryStatus;
  registeredByUserId: string;
  responsibleEmployeeUserId: string;
  pmOwnerUserId: string;
  lastReconciledAt?: string | null;
}

export interface PipelineDto {
  id: number;
  projectId: number;
  repositoryIntegrationId: number;
  repositoryFullName: string;
  name: string;
  executionProvider: ExecutionProvider;
  providerConnectionId?: number | null;
  workflowOrJobIdentifier: string;
  discoveryMode: DiscoveryMode;
  branch: string;
  folderPath?: string | null;
  qualityGatePolicy: QualityGatePolicy;
  sonarqubeAssociationId?: number | null;
  imageRepositoryId?: number | null;
  revisionNumber: number;
  approvalStatus: PipelineApprovalStatus;
  enabled: boolean;
  configuredByUserId: string;
  approvedByUserId?: string | null;
  approvedAt?: string | null;
}

export interface BuildDto {
  id: number;
  projectId: number;
  pipelineId: number;
  pipelineName: string;
  executionProvider: ExecutionProvider;
  buildNumber: number;
  branch: string;
  commitSha?: string | null;
  status: BuildStatus;
  triggeredByUserId: string;
  latestAttemptId?: number | null;
  createdAt: string;
}

export interface BuildAttemptDto {
  id: number;
  buildId: number;
  pipelineId: number;
  attemptNumber: number;
  correlationUuid: string;
  executionProvider: ExecutionProvider;
  githubRunId?: number | null;
  githubRunAttempt?: number | null;
  jenkinsQueueId?: number | null;
  jenkinsBuildNumber?: number | null;
  providerExecutionUrl?: string | null;
  dispatchStatus: DispatchStatus;
  status: BuildStatus;
  failureReason?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
  durationSeconds?: number | null;
  triggeredByUserId: string;
  recoveredByUserId?: string | null;
  lastReconciledAt?: string | null;
}

export interface SonarAssociationDto {
  id: number;
  connectionId: number;
  projectId: number;
  repositoryIntegrationId: number;
  sonarProjectKey: string;
  sonarProjectName: string;
  discoveryMode: DiscoveryMode;
  status: string;
}

export interface SonarAnalysisDto {
  id: number;
  associationId: number;
  sonarProjectKey: string;
  buildAttemptId: number | null;
  triggerSource: 'CICD_BUILD' | 'STANDALONE';
  codeAnalysisRunId: number | null;
  ceTaskId?: string | null;
  analysisId?: string | null;
  lifecycleStatus: string;
  qualityGateStatus: QualityGateStatus;
  bugs?: number | null;
  vulnerabilities?: number | null;
  codeSmells?: number | null;
  coverage?: number | null;
  duplicatedLinesDensity?: number | null;
  maintainabilityRating?: string | null;
  errorMessage?: string | null;
  analyzedAt?: string | null;
}

export interface ContainerImageRepoDto {
  id: number;
  registryConnectionId: number;
  projectId: number;
  repositoryIntegrationId?: number | null;
  imageRepository: string;
  discoveryMode: DiscoveryMode;
  status: string;
}

export interface ContainerImageDto {
  id: number;
  imageRepositoryId: number;
  imageRepository: string;
  buildAttemptId?: number | null;
  pipelineId?: number | null;
  projectId: number;
  digest: string;
  tag?: string | null;
  mediaType?: string | null;
  sizeBytes?: number | null;
  os?: string | null;
  architecture?: string | null;
  digestVerified: boolean;
  availabilityStatus: string;
  publishedAt?: string | null;
  discoveredAt: string;
}

export interface EnvironmentDto {
  id: number;
  projectId: number;
  name: EnvironmentName;
  deploymentTargetUrl?: string | null;
  deploymentMechanism: string;
  requiresApproval: boolean;
  requiresProviderProtection: boolean;
  enforceQualityGate: boolean;
  active: boolean;
}

export interface DeploymentDto {
  id: number;
  projectId: number;
  environmentId: number;
  environmentName: EnvironmentName;
  pipelineId: number;
  buildAttemptId: number;
  containerImageId?: number | null;
  intendedDigest?: string | null;
  reportedDeployedDigest?: string | null;
  digestVerified: boolean;
  versionLabel: string;
  status: DeploymentStatus;
  providerExecutionId?: string | null;
  providerExecutionUrl?: string | null;
  failureReason?: string | null;
  initiatedByUserId: string;
  deployedAt?: string | null;
  createdAt: string;
}

export interface ReleaseDto {
  id: number;
  projectId: number;
  pipelineId: number;
  buildId: number;
  buildAttemptId: number;
  sonarqubeAnalysisId?: number | null;
  containerImageId?: number | null;
  imageDigest?: string | null;
  deploymentId: number;
  version: string;
  releaseNotes?: string | null;
  status: string;
  releasedByUserId: string;
  releasedAt: string;
}

export interface RollbackDto {
  id: number;
  projectId: number;
  environmentId: number;
  failedDeploymentId: number;
  targetReleaseId: number;
  targetDeploymentId: number;
  targetDigest?: string | null;
  verifiedRestoredDigest?: string | null;
  digestVerified: boolean;
  status: RollbackStatus;
  reason: string;
  failureReason?: string | null;
  initiatedByUserId: string;
  completedAt?: string | null;
  createdAt: string;
}

export interface DashboardSummary {
  projectId: number;
  totalPipelines: number;
  activePipelines: number;
  totalBuilds: number;
  successfulBuilds: number;
  failedBuilds: number;
  inProgressBuilds: number;
  unknownOutcomeBuilds: number;
  pipelineSuccessRatePercent: number;
  averageBuildDurationSeconds: number;
  providerExecutionCounts: Record<string, number>;
  qualityGateSummary: Record<string, number>;
  containerImagesCount: number;
  deploymentsCount: number;
  environmentDeploymentCounts: Record<string, number>;
  releasesCount: number;
  rollbacksCount: number;
}

export function isAnalysisPipeline(p: PipelineDto): boolean {
  return p.executionProvider === 'JENKINS'
    ? p.workflowOrJobIdentifier === 'NeuroForge-Code-Analysis'
    : p.workflowOrJobIdentifier?.replace(/^\.github\/workflows\//, '') === 'neuroforge-code-analysis.yml';
}
