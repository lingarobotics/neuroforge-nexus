import { ConnectionStatus, HealthStatus } from './cicd.model';

export interface EngineRequest {
  name: string;
  endpointUrl: string;
  connectionType: 'REMOTE_TLS';
  tlsEnabled: true;
  privateHost: boolean;
  caCert: string;
  clientCert: string;
  clientKey: string;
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
