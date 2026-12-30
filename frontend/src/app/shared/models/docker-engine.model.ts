import { ConnectionStatus, HealthStatus } from './cicd.model';

export type EnvironmentClass = 'LOCAL' | 'DEVELOPMENT' | 'TEST' | 'STAGING' | 'PRODUCTION' | 'OTHER';
export type EndpointKind = 'WINDOWS_PIPE_GATEWAY' | 'LINUX_SOCKET_GATEWAY' | 'REMOTE_ENGINE' | 'REMOTE_GATEWAY';
export type MonitoringStatus = 'DISABLED' | 'IDLE' | 'ACTIVE' | 'BACKOFF' | 'INCOMPATIBLE' | 'REAPPROVAL_REQUIRED';

export interface EngineRequest {
  name: string;
  endpointUrl: string;
  connectionType: 'REMOTE_TLS';
  tlsEnabled: true;
  privateHost: boolean;
  caCert: string;
  clientCert: string;
  clientKey: string;
  environmentClass?: EnvironmentClass;
  endpointKind?: EndpointKind;
}
export interface Engine {
  id: number;
  name: string;
  endpointUrl: string;
  status: ConnectionStatus;
  hostApproved: boolean;
  lastHealthStatus: HealthStatus;
  lastHealthMessage: string | null;
  engineVersion: string | null;
  environmentClass?: EnvironmentClass;
  endpointKind?: EndpointKind;
  monitoringEnabled?: boolean;
  monitoringStatus?: MonitoringStatus;
  negotiatedApiVersion?: string | null;
  certificateExpiresAt?: string | null;
}
export interface LocalImage {
  id: string;
  tags: string[];
  repoDigests: string[];
  size: number | null;
  created: number | null;
}
export interface ContainerSummary { id: string; image: string; state: string; }
export interface Publication {
  attemptId: number;
  repositoryId: number;
  digest: string;
  state: 'REPORTED' | 'VERIFIED' | 'FAILED' | 'UNAVAILABLE';
  reportedAt: string;
  verifiedAt: string | null;
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface LifecycleEvent {
  id: number;
  eventTime: string;
  resourceType: string;
  resourceId: string;
  action: string;
}

export interface InfrastructureOverview {
  totalEngines: number;
  healthyEngines: number;
  totalContainers: number;
  runningContainers: number;
  totalLocalImages: number;
  engines: Engine[];
  recentEvents: LifecycleEvent[];
}

export interface PersistedContainer {
  id: number;
  dockerContainerId: string;
  name: string | null;
  localImageId: string | null;
  originalImageReference: string | null;
  state: string;
  healthStatus: string | null;
  restartCount: number;
  lastSeenAt: string;
}

export interface PersistedLocalImage {
  id: number;
  dockerImageId: string;
  repoTagsJson: string | null;
  repoDigestsJson: string | null;
  sizeBytes: number | null;
  lastSeenAt: string;
}

export interface ContainerMetricPoint {
  sampledAt: string;
  cpuPercent: number | null;
  memoryUsageBytes: number | null;
  memoryWorkingSetBytes: number | null;
  memoryLimitBytes: number | null;
  memoryPercent: number | null;
  networkRxBytesPerSecond: number | null;
  networkTxBytesPerSecond: number | null;
  blockReadBytesPerSecond: number | null;
  blockWriteBytesPerSecond: number | null;
  sampleQuality: 'VALID' | 'PARTIAL' | 'RESET' | 'GAP';
}

export interface ProducerSummary {
  attemptId: number;
  buildId: number | null;
  commitSha: string | null;
  branch: string | null;
  provider: string | null;
  publicationState: string | null;
  imageBuildDurationMs: number | null;
  timingSource: string;
}

export interface ProvenanceReport {
  localImageObservationId: number;
  dockerImageId: string;
  verificationStatus: string;
  producers: ProducerSummary[];
}

export interface AvailabilityReport {
  localImageObservationId: number;
  dockerImageId: string;
  locallyPresent: boolean;
  lastLocalObservationAt: string;
  registryAvailability: string;
  retentionStatus: string;
  retentionPolicyReference: string | null;
  lastRegistryVerifiedAt: string | null;
}

export interface CollectionRun {
  id: number;
  collectionType: string;
  status: string;
  startedAt: string;
  completedAt: string | null;
  durationMs: number | null;
  itemsObserved: number;
  safeFailureMessage: string | null;
}
