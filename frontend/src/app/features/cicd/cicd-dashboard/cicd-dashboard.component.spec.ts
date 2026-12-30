import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, Router } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { CicdApiService } from '../../../core/services/cicd-api.service';
import { Milestone2ApiService } from '../../../core/services/milestone2-api.service';
import { EmployeeSummaryDto, ProjectDto } from '../../../shared/models/auth.model';
import { GitHubDiscoveredRepositoryDto, GitHubInstallationDto, PipelineDto, ProviderConnectionDto, RepositoryIntegrationDto } from '../../../shared/models/cicd.model';
import { CicdDashboardComponent } from './cicd-dashboard.component';

describe('CicdDashboardComponent GitHub App installation flow', () => {
  let component: CicdDashboardComponent;
  let fixture: ComponentFixture<CicdDashboardComponent>;
  let cicdApiSpy: jasmine.SpyObj<CicdApiService>;
  let m2ApiSpy: jasmine.SpyObj<Milestone2ApiService>;
  let authStateSpy: jasmine.SpyObj<AuthStateService>;
  let routerSpy: jasmine.SpyObj<Router>;

  const okResponse = <T>(data: T) => ({
    success: true,
    message: 'ok',
    data,
    timestamp: '2026-12-21T00:00:00Z',
    requestId: 'req-1'
  });

  function createWithQueryParams(params: Record<string, string>) {
    TestBed.resetTestingModule();

    cicdApiSpy = jasmine.createSpyObj<CicdApiService>('CicdApiService', [
      'listConnections',
      'registerConnection',
      'createPipeline',
      'listGitHubInstallations',
      'initiateGitHubInstallation',
      'completeGitHubInstallationCallback',
      'approveGitHubInstallation',
      'disconnectGitHubInstallation',
      'discoverGitHubInstallationRepositories',
      'listEmployeeDirectory',
      'registerRepository',
      'getDashboard',
      'listProjectRepositories',
      'listPipelines',
      'listBuilds',
      'listSonarAssociations',
      'listSonarAnalyses',
      'listImageRepositories',
      'listImages',
      'listEnvironments',
      'listDeployments',
      'listReleases',
      'listRollbacks',
      'triggerBuild',
      'reconcileAttempt',
      'rerunBuild'
    ]);
    cicdApiSpy.listConnections.and.returnValue(of(okResponse([])));
    cicdApiSpy.listGitHubInstallations.and.returnValue(of(okResponse([])));
    cicdApiSpy.discoverGitHubInstallationRepositories.and.returnValue(of(okResponse([])));
    cicdApiSpy.listEmployeeDirectory.and.returnValue(of(okResponse([])));
    cicdApiSpy.getDashboard.and.returnValue(of(okResponse(null as never)));
    cicdApiSpy.listProjectRepositories.and.returnValue(of(okResponse([])));
    cicdApiSpy.listPipelines.and.returnValue(of(okResponse([])));
    cicdApiSpy.listBuilds.and.returnValue(of(okResponse([])));
    cicdApiSpy.listSonarAssociations.and.returnValue(of(okResponse([])));
    cicdApiSpy.listSonarAnalyses.and.returnValue(of(okResponse([])));
    cicdApiSpy.listImageRepositories.and.returnValue(of(okResponse([])));
    cicdApiSpy.listImages.and.returnValue(of(okResponse([])));
    cicdApiSpy.listEnvironments.and.returnValue(of(okResponse([])));
    cicdApiSpy.listDeployments.and.returnValue(of(okResponse([])));
    cicdApiSpy.listReleases.and.returnValue(of(okResponse([])));
    cicdApiSpy.listRollbacks.and.returnValue(of(okResponse([])));

    m2ApiSpy = jasmine.createSpyObj<Milestone2ApiService>('Milestone2ApiService', ['getProjects']);
    m2ApiSpy.getProjects.and.returnValue(of(okResponse([])));

    authStateSpy = jasmine.createSpyObj<AuthStateService>('AuthStateService', ['getSession', 'getRoles']);
    authStateSpy.getSession.and.returnValue({ userId: 'ADMIN', email: 'a@b.c', fullName: 'Admin', role: 'ADMIN' } as never);
    authStateSpy.getRoles.and.returnValue(['ADMIN']);

    routerSpy = jasmine.createSpyObj<Router>('Router', ['navigate']);
    routerSpy.navigate.and.returnValue(Promise.resolve(true));

    TestBed.configureTestingModule({
      imports: [CicdDashboardComponent],
      providers: [
        { provide: CicdApiService, useValue: cicdApiSpy },
        { provide: Milestone2ApiService, useValue: m2ApiSpy },
        { provide: AuthStateService, useValue: authStateSpy },
        { provide: Router, useValue: routerSpy },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap(params) } }
        }
      ]
    });

    fixture = TestBed.createComponent(CicdDashboardComponent);
    component = fixture.componentInstance;
  }

  beforeEach(() => {
    sessionStorage.clear();
  });

  const jenkinsConnection = (id: number, status: ProviderConnectionDto['status'],
    health: ProviderConnectionDto['lastHealthStatus']): ProviderConnectionDto => ({
    id, name: `jenkins-${id}`, providerType: 'JENKINS', baseUrl: 'https://jenkins.example.test',
    authType: 'BASIC_API_TOKEN', privateHost: true, hostApproved: true,
    status, lastHealthStatus: health, createdAt: '2026-12-21T00:00:00Z'
  });

  it('offers active Jenkins connections regardless of health and submits the selected ID', async () => {
    createWithQueryParams({});
    cicdApiSpy.listConnections.and.returnValue(of(okResponse([
      jenkinsConnection(5, 'ACTIVE', 'UNHEALTHY'),
      jenkinsConnection(7, 'ACTIVE', 'HEALTHY'),
      jenkinsConnection(8, 'REVOKED', 'UNHEALTHY')
    ])));
    component.selectedProjectId = 2;
    component.activeTab = 'pipelines';
    component.newPipeline.executionProvider = 'JENKINS';
    cicdApiSpy.createPipeline.and.returnValue(of(okResponse({} as PipelineDto)));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const select = fixture.nativeElement.querySelector('[name="pipeConnection"]') as HTMLSelectElement;
    expect(select).not.toBeNull();
    expect(select.options.length).toBe(3); // Placeholder and two ACTIVE connections.
    expect(select.textContent).toContain('UNHEALTHY');
    expect(select.textContent).not.toContain('jenkins-8');

    select.value = select.options[2].value;
    select.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    fixture.detectChanges();
    expect(component.newPipeline.providerConnectionId).toBe(7);
    expect(component.selectedProjectId).toBe(2);
    component.createPipeline();

    expect(cicdApiSpy.createPipeline).toHaveBeenCalledWith(2,
      jasmine.objectContaining({ executionProvider: 'JENKINS', providerConnectionId: 7 }));
  });

  it('requires an active Jenkins ID and clears a stale ID for GitHub Actions', () => {
    createWithQueryParams({});
    component.selectedProjectId = 2;
    component.newPipeline.executionProvider = 'JENKINS';
    component.newPipeline.providerConnectionId = 8;
    component.connections = [jenkinsConnection(8, 'REVOKED', 'UNHEALTHY')];
    component.createPipeline();
    expect(cicdApiSpy.createPipeline).not.toHaveBeenCalled();
    expect(component.errorMessage).toContain('Select an active Jenkins');

    cicdApiSpy.createPipeline.and.returnValue(of(okResponse({} as PipelineDto)));
    component.newPipeline.executionProvider = 'GITHUB_ACTIONS';
    component.createPipeline();
    expect(cicdApiSpy.createPipeline).toHaveBeenCalledWith(2,
      jasmine.objectContaining({ executionProvider: 'GITHUB_ACTIONS', providerConnectionId: null }));
  });

  it('explains a duplicate connection name without discarding form input', () => {
    createWithQueryParams({});
    component.connections = [jenkinsConnection(7, 'ACTIVE', 'HEALTHY')];
    component.newConn.name = 'jenkins-7';
    component.newConn.baseUrl = 'https://jenkins.example.test';
    cicdApiSpy.registerConnection.and.returnValue(throwError(() => ({ status: 409 })));
    component.registerConnection();

    expect(component.errorMessage).toContain('already exists');
    expect(component.newConn.name).toBe('jenkins-7');
    expect(component.newConn.baseUrl).toBe('https://jenkins.example.test');
  });

  it('distinguishes accepted dispatch without a run ID from dispatch failure', () => {
    createWithQueryParams({});
    cicdApiSpy.triggerBuild.and.returnValues(
      of(okResponse({ executionProvider: 'GITHUB_ACTIONS', dispatchStatus: 'DISPATCHED', correlationUuid: 'id' } as never)),
      of(okResponse({ dispatchStatus: 'DISPATCH_FAILED', failureReason: 'Dispatch rejected' } as never))
    );
    component.triggerBuild(3);
    expect(component.statusMessage).toContain('Awaiting GitHub run identification');
    component.triggerBuild(3);
    expect(component.statusMessage).toBeNull();
    expect(component.errorMessage).toBe('Dispatch rejected');
  });

  it('clears stale success and reports an unconfirmed GitHub run', () => {
    createWithQueryParams({});
    component.statusMessage = 'Previous success';
    cicdApiSpy.reconcileAttempt.and.returnValue(throwError(() => ({
      status: 409, error: { message: 'No matching GitHub run is visible yet.' }
    })));
    component.reconcileAttempt(27);
    expect(component.statusMessage).toBeNull();
    expect(component.errorMessage).toBe('No matching GitHub run is visible yet.');
  });

  it('shows the returned attempt state without claiming an unverified transition', () => {
    createWithQueryParams({});
    cicdApiSpy.reconcileAttempt.and.returnValue(of(okResponse({ attemptNumber: 3, status: 'QUEUED' } as never)));
    component.reconcileAttempt(27);
    expect(component.statusMessage).toBe('Build attempt #3 status is QUEUED.');
  });

  it('prevents duplicate rerun requests while one request is pending', () => {
    createWithQueryParams({});
    const response = new Subject<{
      success: boolean;
      message: string;
      data: unknown;
      timestamp: string;
      requestId: string;
    }>();
    cicdApiSpy.rerunBuild.and.returnValue(response as never);

    component.rerunBuild(42);
    component.rerunBuild(42);

    expect(cicdApiSpy.rerunBuild).toHaveBeenCalledTimes(1);
    expect(component.rerunningBuildIds.has(42)).toBeTrue();

    response.next(okResponse({}));
    response.complete();
    expect(component.rerunningBuildIds.has(42)).toBeFalse();
  });

  it('stores stateToken and redirects to GitHub installUrl on initiation', () => {
    createWithQueryParams({});
    const redirectSpy = spyOn(component as unknown as { redirectToExternalUrl: (u: string) => void }, 'redirectToExternalUrl');
    const mockInstall: GitHubInstallationDto = {
      id: 10,
      connectionId: 1,
      lifecycleStatus: 'INITIATED',
      initiatedByUserId: 'ADMIN',
      createdAt: '2026-12-21T00:00:00Z'
    };
    cicdApiSpy.initiateGitHubInstallation.and.returnValue(
      of(okResponse({
        installation: mockInstall,
        installUrl: 'https://github.com/apps/neuroforge/installations/new?state=state-xyz',
        stateToken: 'state-xyz'
      }))
    );

    fixture.detectChanges();
    component.initiateGitHubInstall(1);

    expect(sessionStorage.getItem('nf_github_install_state')).toContain('state-xyz');
    expect(redirectSpy).toHaveBeenCalledWith('https://github.com/apps/neuroforge/installations/new?state=state-xyz');
  });

  it('processes valid GitHub callback query params, refreshes installations, and clears URL params', () => {
    sessionStorage.setItem('nf_github_install_state', JSON.stringify({ stateToken: 'state-ok', connectionId: 1 }));
    createWithQueryParams({ installation_id: '555123', setup_action: 'install', state: 'state-ok' });

    const completed: GitHubInstallationDto = {
      id: 10,
      connectionId: 1,
      installationId: 555123,
      accountLogin: 'neuroforge-org',
      lifecycleStatus: 'PENDING_APPROVAL',
      initiatedByUserId: 'ADMIN',
      createdAt: '2026-12-21T00:00:00Z'
    };
    cicdApiSpy.completeGitHubInstallationCallback.and.returnValue(of(okResponse(completed)));

    fixture.detectChanges();

    expect(component.activeTab).toBe('connections');
    expect(cicdApiSpy.completeGitHubInstallationCallback).toHaveBeenCalledWith({
      stateToken: 'state-ok',
      installationId: 555123,
      setupAction: 'install'
    });
    expect(component.statusMessage).toContain('neuroforge-org');
    expect(component.statusMessage).toContain('555123');
    expect(sessionStorage.getItem('nf_github_install_state')).toBeNull();
    expect(routerSpy.navigate).toHaveBeenCalled();
  });

  it('handles user cancellation without calling callback endpoint', () => {
    createWithQueryParams({ setup_action: 'cancel', state: 'state-cancel' });
    fixture.detectChanges();

    expect(cicdApiSpy.completeGitHubInstallationCallback).not.toHaveBeenCalled();
    expect(component.errorMessage).toContain('cancelled');
    expect(routerSpy.navigate).toHaveBeenCalled();
  });

  it('rejects missing or malformed callback parameters', () => {
    createWithQueryParams({ installation_id: 'abc', state: 'state-1' });
    fixture.detectChanges();

    expect(cicdApiSpy.completeGitHubInstallationCallback).not.toHaveBeenCalled();
    expect(component.errorMessage).toContain('Malformed');
  });

  it('rejects mismatched state token before calling backend', () => {
    sessionStorage.setItem('nf_github_install_state', JSON.stringify({ stateToken: 'expected-state', connectionId: 1 }));
    createWithQueryParams({ installation_id: '555123', setup_action: 'install', state: 'tampered-state' });
    fixture.detectChanges();

    expect(cicdApiSpy.completeGitHubInstallationCallback).not.toHaveBeenCalled();
    expect(component.errorMessage).toContain('mismatch');
  });

  it('deduplicates already-processed callbacks on refresh', () => {
    sessionStorage.setItem('nf_github_callback_done:state-dup:555123', '1');
    createWithQueryParams({ installation_id: '555123', setup_action: 'install', state: 'state-dup' });
    fixture.detectChanges();

    expect(cicdApiSpy.completeGitHubInstallationCallback).not.toHaveBeenCalled();
    expect(routerSpy.navigate).toHaveBeenCalled();
  });

  it('surfaces network failure when callback API fails', () => {
    createWithQueryParams({ installation_id: '555123', setup_action: 'install', state: 'state-net' });
    cicdApiSpy.completeGitHubInstallationCallback.and.returnValue(
      throwError(() => ({ error: { message: 'Invalid GitHub installation state token' } }))
    );
    fixture.detectChanges();

    expect(component.errorMessage).toBe('Invalid GitHub installation state token');
  });

  it('calls disconnectGitHubInstallation and refreshes state on confirmation', () => {
    createWithQueryParams({});
    spyOn(window, 'confirm').and.returnValue(true);
    cicdApiSpy.disconnectGitHubInstallation.and.returnValue(
      of(okResponse<GitHubInstallationDto>({
        id: 10,
        connectionId: 1,
        lifecycleStatus: 'REVOKED',
        initiatedByUserId: 'ADMIN',
        createdAt: '2026-12-21T00:00:00Z'
      }))
    );

    fixture.detectChanges();
    component.disconnectInstallation(10);

    expect(cicdApiSpy.disconnectGitHubInstallation).toHaveBeenCalledWith(10);
    expect(component.statusMessage).toContain('disconnected');
  });

  it('shows Browse Repositories only for ACTIVE installations and discovers repositories', () => {
    const activeInst: GitHubInstallationDto = {
      id: 10,
      connectionId: 1,
      installationId: 195657574,
      accountLogin: 'lingarobotics',
      lifecycleStatus: 'ACTIVE',
      initiatedByUserId: 'ADMIN',
      createdAt: '2026-12-21T00:00:00Z'
    };
    const initiatedInst: GitHubInstallationDto = {
      id: 11,
      connectionId: 1,
      lifecycleStatus: 'INITIATED',
      initiatedByUserId: 'ADMIN',
      createdAt: '2026-12-21T00:00:00Z'
    };
    const discovered: GitHubDiscoveredRepositoryDto[] = [
      {
        id: 888001,
        name: 'learning-insights-lgc',
        full_name: 'lingarobotics/learning-insights-lgc',
        html_url: 'https://github.com/lingarobotics/learning-insights-lgc',
        default_branch: 'main',
        owner: { login: 'lingarobotics' }
      }
    ];

    createWithQueryParams({});
    cicdApiSpy.listGitHubInstallations.and.returnValue(of(okResponse([activeInst, initiatedInst])));
    cicdApiSpy.discoverGitHubInstallationRepositories.and.returnValue(of(okResponse(discovered)));
    component.activeTab = 'connections';
    fixture.detectChanges();

    const browseButtons = Array.from(fixture.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>)
      .filter((b) => b.textContent?.includes('Browse Repositories'));
    expect(browseButtons.length).toBe(1);

    component.browseInstallationRepositories(initiatedInst);
    expect(cicdApiSpy.discoverGitHubInstallationRepositories).not.toHaveBeenCalled();

    component.browseInstallationRepositories(activeInst);
    expect(cicdApiSpy.discoverGitHubInstallationRepositories).toHaveBeenCalledWith(10);
    expect(component.discoveredRepos.length).toBe(1);
    expect(component.discoveringRepos).toBeFalse();
  });

  it('handles empty discovery results and discovery API failure', () => {
    const activeInst: GitHubInstallationDto = {
      id: 10,
      connectionId: 1,
      installationId: 195657574,
      accountLogin: 'lingarobotics',
      lifecycleStatus: 'ACTIVE',
      initiatedByUserId: 'ADMIN',
      createdAt: '2026-12-21T00:00:00Z'
    };

    createWithQueryParams({});
    cicdApiSpy.discoverGitHubInstallationRepositories.and.returnValue(of(okResponse([])));
    fixture.detectChanges();

    component.browseInstallationRepositories(activeInst);
    expect(component.discoveredRepos).toEqual([]);
    expect(component.discoveryError).toBeNull();

    cicdApiSpy.discoverGitHubInstallationRepositories.and.returnValue(
      throwError(() => ({ error: { message: 'GitHub API unavailable' } }))
    );
    component.browseInstallationRepositories(activeInst);
    expect(component.discoveryError).toBe('GitHub API unavailable');
    expect(component.discoveringRepos).toBeFalse();
  });

  it('prevents duplicate registration, filters eligible employees, and registers selected repository', () => {
    const activeInst: GitHubInstallationDto = {
      id: 10,
      connectionId: 1,
      installationId: 195657574,
      accountLogin: 'lingarobotics',
      lifecycleStatus: 'ACTIVE',
      initiatedByUserId: 'ADMIN',
      createdAt: '2026-12-21T00:00:00Z'
    };
    const repoToSelect: GitHubDiscoveredRepositoryDto = {
      id: 888001,
      name: 'learning-insights-lgc',
      full_name: 'lingarobotics/learning-insights-lgc',
      html_url: 'https://github.com/lingarobotics/learning-insights-lgc',
      default_branch: 'main',
      owner: { login: 'lingarobotics' }
    };
    const projects: ProjectDto[] = [
      { id: 5, name: 'Active Project', description: '', status: 'ACTIVE', ownerId: 'PM-1', ownerName: 'PM', createdAt: '', updatedAt: '' },
      { id: 6, name: 'Archived Project', description: '', status: 'ARCHIVED', ownerId: 'PM-1', ownerName: 'PM', createdAt: '', updatedAt: '' }
    ];
    const employees: EmployeeSummaryDto[] = [
      { userId: 'ADMIN', name: 'Admin User', email: 'a@b.c', role: 'ADMIN', employmentStatus: 'ACTIVE' },
      { userId: 'PM-1', name: 'PM User', email: 'pm@b.c', role: 'PROJECT_MANAGER', employmentStatus: 'ACTIVE' },
      { userId: 'PM-NOTICE', name: 'Notice PM', email: 'n@b.c', role: 'PROJECT_MANAGER', employmentStatus: 'IN_NOTICE_PERIOD' },
      { userId: 'DEV-1', name: 'Dev User', email: 'd@b.c', role: 'DEVELOPER', employmentStatus: 'ACTIVE' },
      { userId: 'TERM-1', name: 'Former Admin', email: 't@b.c', role: 'ADMIN', employmentStatus: 'TERMINATED' }
    ];
    const registeredDto: RepositoryIntegrationDto = {
      id: 99,
      projectId: 5,
      providerType: 'GITHUB',
      githubInstallationId: 10,
      externalRepoId: '888001',
      ownerName: 'lingarobotics',
      repoName: 'learning-insights-lgc',
      fullName: 'lingarobotics/learning-insights-lgc',
      htmlUrl: 'https://github.com/lingarobotics/learning-insights-lgc',
      defaultBranch: 'main',
      status: 'ACTIVE',
      registeredByUserId: 'ADMIN',
      responsibleEmployeeUserId: 'PM-1',
      pmOwnerUserId: 'PM-1'
    };

    createWithQueryParams({});
    m2ApiSpy.getProjects.and.returnValue(of(okResponse(projects)));
    cicdApiSpy.listEmployeeDirectory.and.returnValue(of(okResponse(employees)));
    cicdApiSpy.registerRepository.and.returnValue(of(okResponse(registeredDto)));
    fixture.detectChanges();

    expect(component.activeProjects.map((p) => p.id)).toEqual([5]);
    expect(component.eligibleEmployees.map((e) => e.userId)).toEqual(['ADMIN', 'PM-1']);

    component.browsingInstallation = activeInst;
    component.selectDiscoveredRepository(repoToSelect);
    component.registrationTargetProjectId = 5;
    component.registrationResponsibleUserId = 'PM-1';
    component.confirmRepositoryRegistration();

    expect(cicdApiSpy.registerRepository).toHaveBeenCalledWith(5, {
      githubInstallationId: 10,
      externalRepoId: '888001',
      ownerName: 'lingarobotics',
      repoName: 'learning-insights-lgc',
      htmlUrl: 'https://github.com/lingarobotics/learning-insights-lgc',
      defaultBranch: 'main',
      responsibleEmployeeUserId: 'PM-1'
    });
    expect(component.statusMessage).toContain('lingarobotics/learning-insights-lgc');

    // Duplicate prevention
    component.repositories = [registeredDto];
    expect(component.isRepositoryAlreadyRegistered(888001)).toBeTrue();
    component.selectDiscoveredRepository(repoToSelect);
    expect(component.selectedDiscoveredRepo).toBeNull();
  });

  it('surfaces backend authorization or duplicate errors on registration failure', () => {
    const activeInst: GitHubInstallationDto = {
      id: 10,
      connectionId: 1,
      installationId: 195657574,
      accountLogin: 'lingarobotics',
      lifecycleStatus: 'ACTIVE',
      initiatedByUserId: 'ADMIN',
      createdAt: '2026-12-21T00:00:00Z'
    };
    const repoToSelect: GitHubDiscoveredRepositoryDto = {
      id: 888001,
      name: 'learning-insights-lgc',
      full_name: 'lingarobotics/learning-insights-lgc',
      html_url: 'https://github.com/lingarobotics/learning-insights-lgc',
      default_branch: 'main',
      owner: { login: 'lingarobotics' }
    };

    createWithQueryParams({});
    cicdApiSpy.registerRepository.and.returnValue(
      throwError(() => ({ error: { message: 'Only Administrators and authorized Project Managers may register repositories' } }))
    );
    fixture.detectChanges();

    component.browsingInstallation = activeInst;
    component.selectedDiscoveredRepo = repoToSelect;
    component.registrationTargetProjectId = 5;
    component.registrationResponsibleUserId = 'PM-1';
    component.confirmRepositoryRegistration();

    expect(component.registeringRepo).toBeFalse();
    expect(component.errorMessage).toContain('Administrators and authorized Project Managers');
  });

  it('prevents cross-project duplicate registration and handles 409 Conflict clearly', () => {
    const activeInst: GitHubInstallationDto = {
      id: 10,
      connectionId: 1,
      installationId: 195657574,
      accountLogin: 'lingarobotics',
      lifecycleStatus: 'ACTIVE',
      initiatedByUserId: 'ADMIN',
      createdAt: '2026-12-21T00:00:00Z'
    };
    const repoOtherProject: GitHubDiscoveredRepositoryDto = {
      id: 777002,
      name: 'other-project-repo',
      full_name: 'lingarobotics/other-project-repo',
      html_url: 'https://github.com/lingarobotics/other-project-repo',
      default_branch: 'main',
      owner: { login: 'lingarobotics' }
    };
    const projects: ProjectDto[] = [
      { id: 5, name: 'Project A', description: '', status: 'ACTIVE', ownerId: 'PM-1', ownerName: 'PM', createdAt: '', updatedAt: '' },
      { id: 7, name: 'Project B', description: '', status: 'ACTIVE', ownerId: 'PM-1', ownerName: 'PM', createdAt: '', updatedAt: '' }
    ];
    const repoInProjectB: RepositoryIntegrationDto = {
      id: 101,
      projectId: 7,
      providerType: 'GITHUB',
      githubInstallationId: 10,
      externalRepoId: '777002',
      ownerName: 'lingarobotics',
      repoName: 'other-project-repo',
      fullName: 'lingarobotics/other-project-repo',
      htmlUrl: 'https://github.com/lingarobotics/other-project-repo',
      defaultBranch: 'main',
      status: 'ACTIVE',
      registeredByUserId: 'ADMIN',
      responsibleEmployeeUserId: 'ADMIN',
      pmOwnerUserId: 'PM-1'
    };

    createWithQueryParams({});
    m2ApiSpy.getProjects.and.returnValue(of(okResponse(projects)));
    cicdApiSpy.listProjectRepositories.and.callFake((pid: number) =>
      of(okResponse(pid === 7 ? [repoInProjectB] : []))
    );
    cicdApiSpy.discoverGitHubInstallationRepositories.and.returnValue(of(okResponse([repoOtherProject])));
    fixture.detectChanges();

    component.browseInstallationRepositories(activeInst);
    expect(component.isRepositoryAlreadyRegistered(777002)).toBeTrue();

    // Also verify 409 Conflict handling when backend rejects a duplicate
    cicdApiSpy.registerRepository.and.returnValue(
      throwError(() => ({ status: 409, error: { message: 'This external repository is already registered to a NeuroForge project' } }))
    );
    component.browsingInstallation = activeInst;
    component.selectedDiscoveredRepo = repoOtherProject;
    component.registrationTargetProjectId = 5;
    component.registrationResponsibleUserId = 'ADMIN';
    component.allKnownRegisteredRepoIds.clear();
    component.confirmRepositoryRegistration();

    expect(component.errorMessage).toContain('already registered');
    expect(component.selectedDiscoveredRepo).toBeNull();
    expect(component.isRepositoryAlreadyRegistered(777002)).toBeTrue();
  });

  it('distinguishes employee directory loading, empty, error, and retry states', () => {
    createWithQueryParams({});
    cicdApiSpy.listEmployeeDirectory.and.returnValue(
      throwError(() => ({ status: 500, error: { message: 'Directory service unavailable' } }))
    );
    fixture.detectChanges();

    expect(component.loadingEmployees).toBeFalse();
    expect(component.employeeDirectoryError).toBe('Directory service unavailable');
    expect(component.eligibleEmployees).toEqual([]);

    const activeEmployee: EmployeeSummaryDto = {
      userId: 'ADMIN',
      name: 'Admin User',
      email: 'a@b.c',
      role: 'ADMIN',
      employmentStatus: 'ACTIVE'
    };
    cicdApiSpy.listEmployeeDirectory.and.returnValue(of(okResponse([activeEmployee])));
    component.loadEmployeeDirectory();

    expect(component.loadingEmployees).toBeFalse();
    expect(component.employeeDirectoryError).toBeNull();
    expect(component.eligibleEmployees.length).toBe(1);
  });

  it('renders Approve button inside responsive table container for ADMIN on PENDING_APPROVAL pipeline', () => {
    createWithQueryParams({});
    cicdApiSpy.listPipelines.and.returnValue(of(okResponse<PipelineDto[]>([{
      id: 1,
      projectId: 1,
      repositoryIntegrationId: 1,
      repositoryFullName: 'lingarobotics/learning-insights-lgc',
      name: 'Learn with linga',
      executionProvider: 'GITHUB_ACTIONS',
      workflowOrJobIdentifier: '.github/workflows/ci-with-a-very-long-name.yml',
      discoveryMode: 'AUTOMATIC',
      branch: 'main',
      qualityGatePolicy: 'BLOCK_ON_FAIL',
      revisionNumber: 1,
      approvalStatus: 'PENDING_APPROVAL',
      enabled: false,
      configuredByUserId: 'ADMIN'
    }])));
    component.selectedProjectId = 1;
    component.activeTab = 'pipelines';
    fixture.detectChanges();
    component.pipelines = [{
      id: 1,
      projectId: 1,
      repositoryIntegrationId: 1,
      repositoryFullName: 'lingarobotics/learning-insights-lgc',
      name: 'Learn with linga',
      executionProvider: 'GITHUB_ACTIONS',
      workflowOrJobIdentifier: '.github/workflows/ci-with-a-very-long-name.yml',
      discoveryMode: 'AUTOMATIC',
      branch: 'main',
      qualityGatePolicy: 'BLOCK_ON_FAIL',
      revisionNumber: 1,
      approvalStatus: 'PENDING_APPROVAL',
      enabled: false,
      configuredByUserId: 'ADMIN'
    }];
    fixture.detectChanges();

    const wrapper = fixture.nativeElement.querySelector('.table-responsive');
    expect(wrapper).not.toBeNull();
    const approveBtn = Array.from(wrapper.querySelectorAll('button') as NodeListOf<HTMLButtonElement>)
      .find((b) => b.textContent?.trim() === 'Approve');
    expect(approveBtn).toBeDefined();
  });
});
