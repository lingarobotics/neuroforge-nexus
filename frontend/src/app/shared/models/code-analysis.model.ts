export type ReportSection = 'GATE' | 'ISSUES' | 'FILES' | 'LINES' | 'HOTSPOTS' | 'HISTORY';

export interface AnalysisReport {
  gateStatus: string | null;
  rows: Record<string, string | undefined>[];
  total: number | null;
  more: boolean;
}

export interface AnalysisRequest {
  pipelineId: number;
  associationId: number;
  repositoryIntegrationId: number;
  branch: string;
  commitSha?: string;
}

export interface AnalysisRun {
  id: number;
  projectId: number;
  sonarProjectKey: string;
  branch: string;
  commitSha: string | null;
  executionAttemptId: number | null;
  runnerJobId: string | null;
  ceTaskId: string | null;
  analysisId: string | null;
  startedAt: string;
  completedAt: string | null;
  failureMessage: string | null;
  status: 'QUEUED' | 'RUNNING' | 'SUBMITTED' | 'COMPLETED' | 'FAILED' | 'CANCELLED' | 'TIMED_OUT';
}
