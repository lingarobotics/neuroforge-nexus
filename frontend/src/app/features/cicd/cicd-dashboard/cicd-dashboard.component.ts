import { CommonModule } from '@angular/common';
import { Component, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, ParamMap, Router, RouterLink } from '@angular/router';
import { catchError, forkJoin, of } from 'rxjs';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { CicdApiService } from '../../../core/services/cicd-api.service';
import { Milestone2ApiService } from '../../../core/services/milestone2-api.service';
import { EmployeeSummaryDto, ProjectDto } from '../../../shared/models/auth.model';
import {
  BuildAttemptDto,
  BuildDto,
  BuildStatus,
  ContainerImageDto,
  ContainerImageRepoDto,
  DashboardSummary,
  DeploymentDto,
  EnvironmentDto,
  ExecutionProvider,
  GitHubDiscoveredRepositoryDto,
  GitHubInstallationDto,
  PipelineDto,
  isAnalysisPipeline,
  ProviderConnectionDto,
  ProviderType,
  QualityGatePolicy,
  ReleaseDto,
  RepositoryIntegrationDto,
  RollbackDto,
  SonarAnalysisDto,
  SonarAssociationDto
} from '../../../shared/models/cicd.model';

type CicdTab = 'overview' | 'connections' | 'pipelines' | 'builds' | 'quality' | 'deployments';

@Component({
  selector: 'app-cicd-dashboard',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './cicd-dashboard.component.html',
  styleUrl: './cicd-dashboard.component.css'
})
export class CicdDashboardComponent implements OnInit {
  private static readonly GITHUB_STATE_STORAGE_KEY = 'nf_github_install_state';
  private static readonly GITHUB_PROCESSED_PREFIX = 'nf_github_callback_done:';

  private readonly cicdApi = inject(CicdApiService);
  private readonly m2Api = inject(Milestone2ApiService);
  private readonly authState = inject(AuthStateService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  processingGitHubCallback = false;

  activeTab: CicdTab = 'overview';
  projects: ProjectDto[] = [];
  selectedProjectId: number | null = null;

  loading = false;
  errorMessage: string | null = null;
  statusMessage: string | null = null;

  dashboard: DashboardSummary | null = null;
  connections: ProviderConnectionDto[] = [];
  installations: GitHubInstallationDto[] = [];
  employeeDirectory: EmployeeSummaryDto[] = [];
  loadingEmployees = false;
  employeeDirectoryError: string | null = null;
  repositories: RepositoryIntegrationDto[] = [];
  allKnownRegisteredRepoIds = new Set<string>();
  pipelines: PipelineDto[] = [];

  // GitHub Repository Discovery & Registration state
  browsingInstallation: GitHubInstallationDto | null = null;
  discoveredRepos: GitHubDiscoveredRepositoryDto[] = [];
  discoveringRepos = false;
  discoveryError: string | null = null;
  selectedDiscoveredRepo: GitHubDiscoveredRepositoryDto | null = null;
  registrationTargetProjectId: number | null = null;
  registrationResponsibleUserId = '';
  registeringRepo = false;
  builds: BuildDto[] = [];
  rerunningBuildIds = new Set<number>();
  selectedBuildAttempts: BuildAttemptDto[] = [];
  selectedBuildId: number | null = null;
  sonarAssociations: SonarAssociationDto[] = [];
  sonarAnalyses: SonarAnalysisDto[] = [];
  imageRepos: ContainerImageRepoDto[] = [];
  images: ContainerImageDto[] = [];
  environments: EnvironmentDto[] = [];
  deployments: DeploymentDto[] = [];
  releases: ReleaseDto[] = [];
  rollbacks: RollbackDto[] = [];

  // Forms
  newConn = {
    name: '',
    providerType: 'JENKINS' as ProviderType,
    baseUrl: '',
    authType: 'BASIC_API_TOKEN',
    usernameOrAppId: '',
    secretCredential: '',
    webhookSecret: '',
    privateHost: false
  };

  newRepo = {
    githubInstallationId: null as number | null,
    externalRepoId: '',
    ownerName: '',
    repoName: '',
    htmlUrl: '',
    defaultBranch: '',
    responsibleEmployeeUserId: ''
  };

  newPipeline = {
    repositoryIntegrationId: 0,
    name: '',
    executionProvider: 'GITHUB_ACTIONS' as ExecutionProvider,
    providerConnectionId: null as number | null,
    workflowOrJobIdentifier: '',
    branch: '',
    folderPath: '',
    qualityGatePolicy: 'BLOCK_ON_FAIL' as QualityGatePolicy,
    sonarqubeAssociationId: null as number | null,
    imageRepositoryId: null as number | null
  };

  newSonarAssoc = {
    connectionId: 0,
    repositoryIntegrationId: 0,
    sonarProjectKey: '',
    sonarProjectName: ''
  };

  newImageRepo = {
    registryConnectionId: 0,
    repositoryIntegrationId: null as number | null,
    imageRepository: ''
  };

  newDeployment = {
    environmentId: 0,
    buildAttemptId: 0,
    containerImageId: null as number | null,
    versionLabel: ''
  };

  newRollback = {
    failedDeploymentId: 0,
    targetReleaseId: 0,
    reason: ''
  };

  ngOnInit(): void {
    this.loadProjects();
    this.loadGlobalConnections();
    if (this.canRegisterRepo) {
      this.loadEmployeeDirectory();
    }
    this.handleGitHubCallbackParams(this.route.snapshot.queryParamMap);
  }

  get currentUserId(): string | null {
    return this.authState.getSession()?.userId ?? null;
  }

  get isAdmin(): boolean {
    return this.authState.getRoles().includes('ADMIN');
  }

  get isProjectManager(): boolean {
    return this.authState.getRoles().includes('PROJECT_MANAGER');
  }

  get isDevOps(): boolean {
    return this.authState.getRoles().includes('DEVOPS_ENGINEER');
  }

  get canRegisterRepo(): boolean {
    return this.isAdmin || this.isProjectManager;
  }

  get canConfigurePipeline(): boolean {
    return this.isAdmin || this.isProjectManager || this.isDevOps;
  }

  get canOperateBuilds(): boolean {
    return this.isAdmin || this.isProjectManager || this.isDevOps;
  }

  get canRecoverBuilds(): boolean {
    return this.isAdmin || this.isDevOps;
  }

  get canApproveProduction(): boolean {
    return this.isAdmin || this.isProjectManager;
  }

  get activeProjects(): ProjectDto[] {
    return this.projects.filter((p) => p.status === 'ACTIVE');
  }

  get activeJenkinsConnections(): ProviderConnectionDto[] {
    return this.connections.filter((c) => c.providerType === 'JENKINS' && c.status === 'ACTIVE');
  }

  get eligibleEmployees(): EmployeeSummaryDto[] {
    return this.employeeDirectory.filter(
      (e) =>
        e.employmentStatus === 'ACTIVE' &&
        (e.role === 'ADMIN' || e.role === 'PROJECT_MANAGER')
    );
  }

  setTab(tab: CicdTab): void {
    this.activeTab = tab;
    this.errorMessage = null;
    this.statusMessage = null;
  }

  loadProjects(): void {
    this.m2Api.getProjects().subscribe({
      next: (res) => {
        this.projects = res.data ?? [];
        if (this.projects.length > 0 && this.selectedProjectId === null) {
          this.selectedProjectId = this.projects[0].id;
          this.refreshProjectData();
        }
      },
      error: () => {
        this.errorMessage = 'Failed to load accessible projects.';
      }
    });
  }

  loadEmployeeDirectory(): void {
    this.loadingEmployees = true;
    this.employeeDirectoryError = null;
    this.cicdApi.listEmployeeDirectory().subscribe({
      next: (res) => {
        this.loadingEmployees = false;
        this.employeeDirectory = res.data ?? [];
      },
      error: (err) => {
        this.loadingEmployees = false;
        this.employeeDirectory = [];
        this.employeeDirectoryError =
          err?.error?.message ?? 'Failed to load eligible employees. Please retry.';
      }
    });
  }

  loadGlobalConnections(): void {
    this.cicdApi.listConnections().subscribe({
      next: (res) => (this.connections = res.data ?? []),
      error: () => {}
    });
    this.cicdApi.listGitHubInstallations().subscribe({
      next: (res) => (this.installations = res.data ?? []),
      error: () => {}
    });
  }

  onProjectChange(): void {
    this.selectedBuildId = null;
    this.newPipeline.sonarqubeAssociationId = this.newPipeline.imageRepositoryId = null;
    this.repositories = [];
    this.pipelines = [];
    this.builds = [];
    this.sonarAnalyses = [];
    this.images = [];
    this.selectedBuildAttempts = [];
    this.refreshProjectData();
  }

  qualityState: 'loading' | 'ready' | 'error' = 'loading';
  readonly isAnalysisPipeline = isAnalysisPipeline;
  private refreshId = 0;

  refreshProjectData(): void {
    const request = ++this.refreshId;
    if (!this.selectedProjectId) return;
    const pid = this.selectedProjectId;
    this.loading = true;
    this.errorMessage = null;

    const current = () => request === this.refreshId && pid === this.selectedProjectId;
    const failed = () => {
      if (current()) this.errorMessage = 'Some CI/CD records could not be loaded. Please refresh.';
    };
    this.cicdApi.getDashboard(pid).subscribe({
      next: (res) => {
        if (!current()) return;
        this.dashboard = res.data;
        this.loading = false;
      },
      error: (err) => {
        if (!current()) return;
        this.loading = false;
        this.errorMessage = err?.error?.message ?? 'Failed to load CI/CD dashboard metrics.';
      }
    });
    this.cicdApi.listProjectRepositories(pid).subscribe({
      next: (r) => {
        if (!current()) return;
        if (!r.success || !r.data) return failed();
        this.repositories = r.data;
        for (const repo of this.repositories) {
          this.allKnownRegisteredRepoIds.add(repo.externalRepoId);
        }
      }, error: failed
    });
    this.cicdApi.listPipelines(pid).subscribe({
      next: r => {
        if (!current()) return;
        if (!r.success || !r.data) return failed();
        this.pipelines = r.data;
      }, error: failed
    });
    this.cicdApi.listBuilds(pid).subscribe({
      next: r => {
        if (!current()) return;
        if (!r.success || !r.data) return failed();
        this.builds = r.data;
      }, error: failed
    });
    this.qualityState = 'loading';
    this.sonarAssociations = [];
    this.imageRepos = [];
    forkJoin({
      associations: this.cicdApi.listSonarAssociations(pid),
      analyses: this.cicdApi.listSonarAnalyses(pid),
      repos: this.cicdApi.listImageRepositories(pid),
      images: this.cicdApi.listImages(pid)
    }).subscribe({
      next: data => {
        if (request !== this.refreshId || pid !== this.selectedProjectId) return;
        if (Object.values(data).some(result => !result.success || !result.data)) {
          this.qualityState = 'error';
          return;
        }
        this.sonarAssociations = data.associations.data ?? [];
        this.sonarAnalyses = data.analyses.data ?? [];
        this.imageRepos = data.repos.data ?? [];
        this.images = data.images.data ?? [];
        this.qualityState = 'ready';
      },
      error: () => { if (request === this.refreshId) this.qualityState = 'error'; }
    });
    this.cicdApi.listEnvironments(pid).subscribe({
      next: r => {
        if (!current()) return;
        if (!r.success || !r.data) return failed();
        this.environments = r.data;
      }, error: failed
    });
    this.cicdApi.listDeployments(pid).subscribe({
      next: r => {
        if (!current()) return;
        if (!r.success || !r.data) return failed();
        this.deployments = r.data;
      }, error: failed
    });
    this.cicdApi.listReleases(pid).subscribe({
      next: r => {
        if (!current()) return;
        if (!r.success || !r.data) return failed();
        this.releases = r.data;
      }, error: failed
    });
    this.cicdApi.listRollbacks(pid).subscribe({
      next: r => {
        if (!current()) return;
        if (!r.success || !r.data) return failed();
        this.rollbacks = r.data;
      }, error: failed
    });
  }

  registerConnection(): void {
    this.errorMessage = null;
    this.cicdApi.registerConnection(this.newConn).subscribe({
      next: () => {
        this.statusMessage = 'Provider connection registered.';
        this.newConn.name = '';
        this.newConn.baseUrl = '';
        this.newConn.secretCredential = '';
        this.newConn.webhookSecret = '';
        this.loadGlobalConnections();
      },
      error: (err) => {
        this.errorMessage = err?.status === 409 && this.connections.some((c) => c.name === this.newConn.name.trim())
          ? 'A connection with this name already exists. Review its URL and health, or choose a different name.'
          : err?.error?.message ?? 'Failed to register connection.';
        if (err?.status === 409) this.loadGlobalConnections();
      }
    });
  }

  approveConnection(conn: ProviderConnectionDto): void {
    this.cicdApi.approveConnection(conn.id, conn.privateHost).subscribe({
      next: () => {
        this.statusMessage = `Connection ${conn.name} approved.`;
        this.loadGlobalConnections();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to approve connection.')
    });
  }

  checkHealth(connId: number): void {
    this.cicdApi.checkConnectionHealth(connId).subscribe({
      next: (res) => {
        this.statusMessage = `Health check: ${res.data?.lastHealthStatus} (${res.data?.lastHealthMessage ?? ''})`;
        this.loadGlobalConnections();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Health check failed.')
    });
  }

  initiateGitHubInstall(connId: number): void {
    this.errorMessage = null;
    this.statusMessage = null;
    this.cicdApi.initiateGitHubInstallation(connId).subscribe({
      next: (res) => {
        const installUrl = res.data?.installUrl;
        const stateToken = res.data?.stateToken;
        if (!installUrl || !stateToken) {
          this.errorMessage = 'Invalid initiation response from server.';
          return;
        }
        this.storePendingGitHubState(stateToken, connId);
        this.statusMessage = 'Redirecting to GitHub to authorize the NeuroForge App installation...';
        this.loadGlobalConnections();
        this.redirectToExternalUrl(installUrl);
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to initiate GitHub App installation.')
    });
  }

  protected redirectToExternalUrl(url: string): void {
    window.location.assign(url);
  }

  private handleGitHubCallbackParams(params: ParamMap): void {
    const installationIdRaw = params.get('installation_id');
    const setupAction = params.get('setup_action');
    const state = params.get('state');
    const error = params.get('error');
    const errorDescription = params.get('error_description');

    const hasCallbackParams =
      installationIdRaw !== null || setupAction !== null || state !== null || error !== null;
    if (!hasCallbackParams) {
      return;
    }

    this.activeTab = 'connections';

    if (error || setupAction === 'cancel') {
      this.clearPendingGitHubState();
      this.clearCallbackQueryParams();
      this.errorMessage = error
        ? `GitHub App installation failed: ${errorDescription || error}`
        : 'GitHub App installation was cancelled.';
      return;
    }

    const installationId = Number(installationIdRaw);
    if (!state || !state.trim() || !installationIdRaw || !Number.isInteger(installationId) || installationId <= 0) {
      this.clearCallbackQueryParams();
      this.errorMessage = 'Malformed or incomplete GitHub installation callback parameters.';
      return;
    }

    const processedKey = `${CicdDashboardComponent.GITHUB_PROCESSED_PREFIX}${state}:${installationId}`;
    if (this.processingGitHubCallback || this.safeSessionGet(processedKey) === '1') {
      this.clearCallbackQueryParams();
      return;
    }

    const pending = this.readPendingGitHubState();
    if (pending?.stateToken && pending.stateToken !== state) {
      this.clearPendingGitHubState();
      this.clearCallbackQueryParams();
      this.errorMessage = 'GitHub installation state token mismatch. Please initiate the installation again.';
      return;
    }

    this.processingGitHubCallback = true;
    this.errorMessage = null;
    this.statusMessage = 'Completing GitHub App installation...';

    this.cicdApi
      .completeGitHubInstallationCallback({
        stateToken: state,
        installationId,
        setupAction
      })
      .subscribe({
        next: (res) => {
          this.processingGitHubCallback = false;
          this.safeSessionSet(processedKey, '1');
          this.clearPendingGitHubState();
          this.clearCallbackQueryParams();

          const inst = res.data;
          const account = inst?.accountLogin ?? 'GitHub account';
          const extId = inst?.installationId ?? installationId;
          const status = inst?.lifecycleStatus ?? 'PENDING_APPROVAL';
          this.statusMessage =
            status === 'ACTIVE'
              ? `GitHub App installation #${extId} for ${account} is ACTIVE.`
              : `GitHub App installation #${extId} for ${account} authorized (${status}). Admin approval is required to activate.`;
          this.loadGlobalConnections();
        },
        error: (err) => {
          this.processingGitHubCallback = false;
          this.clearCallbackQueryParams();
          this.errorMessage =
            err?.error?.message ?? 'Failed to complete GitHub App installation callback.';
        }
      });
  }

  private storePendingGitHubState(stateToken: string, connectionId: number): void {
    this.safeSessionSet(
      CicdDashboardComponent.GITHUB_STATE_STORAGE_KEY,
      JSON.stringify({ stateToken, connectionId, issuedAt: Date.now() })
    );
  }

  private readPendingGitHubState(): { stateToken?: string; connectionId?: number; issuedAt?: number } | null {
    const raw = this.safeSessionGet(CicdDashboardComponent.GITHUB_STATE_STORAGE_KEY);
    if (!raw) return null;
    try {
      return JSON.parse(raw) as { stateToken?: string; connectionId?: number; issuedAt?: number };
    } catch {
      return null;
    }
  }

  private clearPendingGitHubState(): void {
    try {
      sessionStorage.removeItem(CicdDashboardComponent.GITHUB_STATE_STORAGE_KEY);
    } catch {
      // Ignore storage access errors
    }
  }

  private clearCallbackQueryParams(): void {
    this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {},
      replaceUrl: true
    });
  }

  private safeSessionGet(key: string): string | null {
    try {
      return sessionStorage.getItem(key);
    } catch {
      return null;
    }
  }

  private safeSessionSet(key: string, value: string): void {
    try {
      sessionStorage.setItem(key, value);
    } catch {
      // Ignore storage access errors
    }
  }

  approveInstallation(id: number): void {
    this.cicdApi.approveGitHubInstallation(id).subscribe({
      next: () => {
        this.statusMessage = 'GitHub App installation approved.';
        this.loadGlobalConnections();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Approval failed.')
    });
  }

  disconnectInstallation(id: number): void {
    if (!confirm('Disconnect this GitHub App installation and revoke linked repositories?')) return;
    this.cicdApi.disconnectGitHubInstallation(id).subscribe({
      next: () => {
        this.statusMessage = 'GitHub App installation disconnected.';
        this.loadGlobalConnections();
        this.refreshProjectData();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Disconnect failed.')
    });
  }

  browseInstallationRepositories(inst: GitHubInstallationDto): void {
    if (inst.lifecycleStatus !== 'ACTIVE' || this.discoveringRepos) {
      return;
    }
    this.browsingInstallation = inst;
    this.discoveringRepos = true;
    this.discoveryError = null;
    this.discoveredRepos = [];
    this.selectedDiscoveredRepo = null;
    this.errorMessage = null;

    this.cicdApi.discoverGitHubInstallationRepositories(inst.id).subscribe({
      next: (res) => {
        this.discoveringRepos = false;
        this.discoveredRepos = res.data ?? [];
        this.refreshKnownRegisteredRepositories();
      },
      error: (err) => {
        this.discoveringRepos = false;
        this.discoveryError =
          err?.error?.message ?? 'Failed to discover repositories from GitHub App installation.';
      }
    });
  }

  refreshKnownRegisteredRepositories(): void {
    const known = new Set<string>(this.repositories.map((r) => r.externalRepoId));
    if (this.projects.length === 0) {
      this.allKnownRegisteredRepoIds = known;
      return;
    }
    const calls = this.projects.map((p) =>
      this.cicdApi.listProjectRepositories(p.id).pipe(catchError(() => of(null)))
    );
    forkJoin(calls).subscribe((responses) => {
      for (const res of responses) {
        for (const repo of res?.data ?? []) {
          known.add(repo.externalRepoId);
        }
      }
      this.allKnownRegisteredRepoIds = known;
    });
  }

  closeRepositoryDiscovery(): void {
    this.browsingInstallation = null;
    this.discoveredRepos = [];
    this.discoveryError = null;
    this.selectedDiscoveredRepo = null;
  }

  isRepositoryAlreadyRegistered(externalRepoId: number): boolean {
    const extId = String(externalRepoId);
    return (
      this.allKnownRegisteredRepoIds.has(extId) ||
      this.repositories.some((r) => r.externalRepoId === extId)
    );
  }

  selectDiscoveredRepository(repo: GitHubDiscoveredRepositoryDto): void {
    if (this.isRepositoryAlreadyRegistered(repo.id)) {
      return;
    }
    this.selectedDiscoveredRepo = repo;
    this.errorMessage = null;

    const active = this.activeProjects;
    if (this.selectedProjectId && active.some((p) => p.id === this.selectedProjectId)) {
      this.registrationTargetProjectId = this.selectedProjectId;
    } else {
      this.registrationTargetProjectId = active[0]?.id ?? null;
    }

    const eligible = this.eligibleEmployees;
    if (this.currentUserId && eligible.some((e) => e.userId === this.currentUserId)) {
      this.registrationResponsibleUserId = this.currentUserId;
    } else {
      this.registrationResponsibleUserId = eligible[0]?.userId ?? '';
    }
  }

  getRepositoryOwner(repo: GitHubDiscoveredRepositoryDto): string {
    return repo.owner?.login?.trim() || repo.full_name.split('/')[0] || '';
  }

  confirmRepositoryRegistration(): void {
    if (
      !this.browsingInstallation ||
      !this.selectedDiscoveredRepo ||
      !this.registrationTargetProjectId ||
      !this.registrationResponsibleUserId ||
      this.registeringRepo
    ) {
      return;
    }
    const repo = this.selectedDiscoveredRepo;
    if (this.isRepositoryAlreadyRegistered(repo.id)) {
      this.errorMessage = `Repository ${repo.full_name} is already registered in NeuroForge.`;
      return;
    }

    this.registeringRepo = true;
    this.errorMessage = null;
    this.statusMessage = null;

    this.cicdApi
      .registerRepository(this.registrationTargetProjectId, {
        githubInstallationId: this.browsingInstallation.id,
        externalRepoId: String(repo.id),
        ownerName: this.getRepositoryOwner(repo),
        repoName: repo.name,
        htmlUrl: repo.html_url,
        defaultBranch: repo.default_branch ?? undefined,
        responsibleEmployeeUserId: this.registrationResponsibleUserId
      })
      .subscribe({
        next: (res) => {
          this.registeringRepo = false;
          this.selectedDiscoveredRepo = null;
          this.allKnownRegisteredRepoIds.add(String(repo.id));
          this.statusMessage = `Repository ${res.data?.fullName ?? repo.full_name} registered successfully.`;
          this.selectedProjectId = this.registrationTargetProjectId;
          this.refreshProjectData();
        },
        error: (err) => {
          this.registeringRepo = false;
          if (err?.status === 409) {
            this.allKnownRegisteredRepoIds.add(String(repo.id));
            this.selectedDiscoveredRepo = null;
            this.errorMessage =
              err?.error?.message ??
              `Repository ${repo.full_name} is already registered to a NeuroForge project.`;
          } else {
            this.errorMessage = err?.error?.message ?? 'Failed to register repository.';
          }
        }
      });
  }

  registerRepository(): void {
    if (!this.selectedProjectId) return;
    this.cicdApi.registerRepository(this.selectedProjectId, this.newRepo).subscribe({
      next: () => {
        this.statusMessage = 'Repository registered to project.';
        this.newRepo.externalRepoId = '';
        this.newRepo.ownerName = '';
        this.newRepo.repoName = '';
        this.newRepo.htmlUrl = '';
        this.refreshProjectData();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to register repository.')
    });
  }

  reconcileRepository(repoId: number): void {
    this.cicdApi.reconcileRepository(repoId).subscribe({
      next: () => {
        this.statusMessage = 'Repository reconciled.';
        this.refreshProjectData();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Reconciliation failed.')
    });
  }

  createPipeline(): void {
    if (!this.selectedProjectId) return;
    if (this.newPipeline.executionProvider === 'JENKINS' &&
        !this.activeJenkinsConnections.some((c) => c.id === this.newPipeline.providerConnectionId)) {
      this.errorMessage = 'Select an active Jenkins provider connection before saving the pipeline.';
      return;
    }
    this.errorMessage = null;
    const payload = {
      ...this.newPipeline,
      providerConnectionId: this.newPipeline.executionProvider === 'JENKINS'
        ? this.newPipeline.providerConnectionId : null
    };
    this.cicdApi.createPipeline(this.selectedProjectId, payload).subscribe({
      next: () => {
        this.statusMessage = 'Pipeline created (awaiting Administrator approval).';
        this.newPipeline.name = '';
        this.newPipeline.workflowOrJobIdentifier = '';
        this.newPipeline.branch = '';
        this.refreshProjectData();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to create pipeline.')
    });
  }

  approvePipeline(pipelineId: number): void {
    this.cicdApi.approvePipeline(pipelineId, true).subscribe({
      next: () => {
        this.statusMessage = 'Pipeline approved and enabled.';
        this.refreshProjectData();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to approve pipeline.')
    });
  }

  togglePipeline(p: PipelineDto): void {
    this.cicdApi.togglePipeline(p.id, !p.enabled).subscribe({
      next: () => this.refreshProjectData(),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to toggle pipeline.')
    });
  }

  private showDispatchResult(attempt?: BuildAttemptDto | null): void {
    if (!attempt || attempt.dispatchStatus !== 'DISPATCHED') {
      this.errorMessage = attempt?.failureReason || 'Dispatch has not been confirmed. Check build history.';
      return;
    }
    const identity = attempt.executionProvider === 'GITHUB_ACTIONS'
      ? (attempt.githubRunId ? ` GitHub run ${attempt.githubRunId}.` : ' Awaiting GitHub run identification.')
      : '';
    this.statusMessage = `Dispatch accepted.${identity} Correlation UUID ${attempt.correlationUuid}.`;
  }

  triggerBuild(pipelineId: number): void {
    this.statusMessage = null;
    this.errorMessage = null;
    this.cicdApi.triggerBuild(pipelineId).subscribe({
      next: (res) => {
        this.refreshProjectData();
        this.showDispatchResult(res.data);
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to trigger build.')
    });
  }

  viewAttempts(buildId: number): void {
    this.selectedBuildId = buildId;
    this.cicdApi.listBuildAttempts(buildId).subscribe({
      next: (res) => (this.selectedBuildAttempts = res.data ?? []),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to load build attempts.')
    });
  }

  rerunBuild(buildId: number): void {
    if (this.rerunningBuildIds.has(buildId)) {
      return;
    }
    this.rerunningBuildIds.add(buildId);
    this.statusMessage = null;
    this.errorMessage = null;
    this.cicdApi.rerunBuild(buildId).subscribe({
      next: (res) => {
        this.rerunningBuildIds.delete(buildId);
        this.refreshProjectData();
        this.showDispatchResult(res.data);
        if (this.selectedBuildId === buildId) this.viewAttempts(buildId);
      },
      error: (err) => {
        this.rerunningBuildIds.delete(buildId);
        this.errorMessage = err?.error?.message ?? 'Rerun failed.';
      }
    });
  }

  reconcileAttempt(attemptId: number): void {
    this.statusMessage = null;
    this.errorMessage = null;
    this.cicdApi.reconcileAttempt(attemptId).subscribe({
      next: (response) => {
        if (!response.success || !response.data) {
          this.errorMessage = response.message || 'Reconciliation incomplete.';
          return;
        }
        this.statusMessage = `Build attempt #${response.data.attemptNumber} status is ${response.data.status}.`;
        this.refreshProjectData();
        if (this.selectedBuildId) this.viewAttempts(this.selectedBuildId);
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Reconciliation failed.')
    });
  }

  cancelAttempt(attemptId: number): void {
    this.cicdApi.cancelAttempt(attemptId).subscribe({
      next: () => {
        this.statusMessage = 'BuildAttempt cancelled.';
        this.refreshProjectData();
        if (this.selectedBuildId) this.viewAttempts(this.selectedBuildId);
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Cancel failed.')
    });
  }

  recoverAttempt(attemptId: number, status: BuildStatus): void {
    const note = prompt('Enter operator recovery verification note:') ?? 'Operator verified outcome';
    this.cicdApi.recoverAttempt(attemptId, status, note).subscribe({
      next: () => {
        this.statusMessage = `Attempt recovered as ${status}.`;
        this.refreshProjectData();
        if (this.selectedBuildId) this.viewAttempts(this.selectedBuildId);
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Recovery failed.')
    });
  }

  associateSonarProject(): void {
    if (!this.selectedProjectId) return;
    this.cicdApi
      .associateSonarProject(this.selectedProjectId, {
        ...this.newSonarAssoc,
        discoveryMode: 'MANUAL_VERIFIED'
      })
      .subscribe({
        next: () => {
          this.statusMessage = 'SonarQube project associated.';
          this.refreshProjectData();
        },
        error: (err) => (this.errorMessage = err?.error?.message ?? 'SonarQube association failed.')
      });
  }

  refreshSonarAnalysis(analysisId: number): void {
    this.cicdApi.refreshSonarAnalysis(analysisId).subscribe({
      next: () => {
        this.statusMessage = 'SonarQube analysis refreshed.';
        this.refreshProjectData();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Refresh failed.')
    });
  }

  associateImageRepo(): void {
    if (!this.selectedProjectId) return;
    this.cicdApi
      .associateImageRepository(this.selectedProjectId, {
        ...this.newImageRepo,
        discoveryMode: 'MANUAL_VERIFIED'
      })
      .subscribe({
        next: () => {
          this.statusMessage = 'Container image repository associated.';
          this.refreshProjectData();
        },
        error: (err) => (this.errorMessage = err?.error?.message ?? 'Image repository association failed.')
      });
  }

  discoverImages(imageRepoId: number): void {
    this.cicdApi.discoverImages(imageRepoId).subscribe({
      next: (res) => {
        this.statusMessage = `Discovered ${res.data?.length ?? 0} container image manifests.`;
        this.refreshProjectData();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Image discovery failed.')
    });
  }

  initiateDeployment(): void {
    this.cicdApi.initiateDeployment(this.newDeployment).subscribe({
      next: (res) => {
        this.statusMessage = `Deployment created (${res.data?.status}).`;
        this.refreshProjectData();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to initiate deployment.')
    });
  }

  approveDeployment(d: DeploymentDto, approved: boolean): void {
    const providerProtected = d.environmentName === 'PRODUCTION'
      ? confirm('Confirm provider-side deployment protection (GitHub/Jenkins approval) is also satisfied?')
      : true;
    this.cicdApi
      .decideApproval(d.id, { approved, providerProtectionVerified: providerProtected })
      .subscribe({
        next: () => {
          this.statusMessage = approved ? 'Deployment approved.' : 'Deployment rejected.';
          this.refreshProjectData();
        },
        error: (err) => (this.errorMessage = err?.error?.message ?? 'Approval decision failed.')
      });
  }

  initiateRollback(): void {
    if (!confirm('Initiate verified artifact rollback to the selected immutable release digest?')) return;
    this.cicdApi.initiateRollback(this.newRollback).subscribe({
      next: () => {
        this.statusMessage = 'Rollback initiated.';
        this.refreshProjectData();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to initiate rollback.')
    });
  }
}
