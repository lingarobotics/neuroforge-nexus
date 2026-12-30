import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { of, Subject, throwError } from 'rxjs';
import { ApiClientService } from '../../core/services/api-client.service';
import { KeycloakService } from '../../core/auth/keycloak.service';
import { jwtInterceptor } from '../../core/interceptors/jwt.interceptor';
import { AuthStateService } from '../../core/auth/auth-state.service';
import { CodeAnalysisApiService } from '../../core/services/code-analysis-api.service';
import { DockerEngineApiService } from '../../core/services/docker-engine-api.service';
import { CodeAnalysisComponent } from '../code-analysis/code-analysis.component';
import { ContainerManagementComponent } from '../containers/container-management.component';

describe('M3 integration views', () => {
  const response = (data: unknown[]) => ({success: true, data});
  const api = {get: jasmine.createSpy(), post: jasmine.createSpy()};
  function configure(role = 'ADMIN') {
    api.get.and.returnValue(of(response([])));
    TestBed.configureTestingModule({providers: [provideRouter([]),
      {provide: AuthStateService, useValue: {getRoles: () => [role]}},
      {provide: ApiClientService, useValue: api}]});
  }

  it('uses the authenticated shared origin for analysis and approval', async () => {
    TestBed.configureTestingModule({providers: [provideRouter([]), provideHttpClient(withInterceptors([jwtInterceptor])),
      provideHttpClientTesting(), {provide: KeycloakService, useValue: {
        getApiBaseUrl: () => '/test-origin', updateToken: () => Promise.resolve(), getToken: () => 'fixture'
      }}]});
    const http = TestBed.inject(HttpTestingController);
    TestBed.inject(CodeAnalysisApiService).history(2).subscribe();
    TestBed.inject(DockerEngineApiService).action(3, 'approve').subscribe();
    await Promise.resolve();
    for (const [method, url] of [['GET', '/code-analysis/projects/2/runs'], ['POST', '/containers/engines/3/approve']]) {
      const req = http.expectOne({method, url: '/test-origin' + url});
      expect(req.request.headers.get('Authorization')).toBe('Bearer fixture');
      req.flush(response([]));
    }
    http.verify();
  });

  it('distinguishes loading, authorization failure and empty project lists', () => {
    configure();
    const projects = new Subject<unknown>();
    api.get.and.returnValue(projects);
    const fixture = TestBed.createComponent(CodeAnalysisComponent);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Retrieving');
    projects.error({status: 403});
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('do not have access');
    expect(fixture.nativeElement.textContent).not.toContain('No active');
    api.get.and.returnValue(of(response([])));
    fixture.componentInstance.loadProjects();
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('No active projects');
  });

  it('distinguishes a missing task ID from a submitted task and refreshes the gate', () => {
    configure('DEVELOPER');
    const fixture = TestBed.createComponent(CodeAnalysisComponent);
    fixture.detectChanges();
    const view = fixture.componentInstance;
    view.project = 2;
    const run = {id: 6, executionAttemptId: 36, status: 'RUNNING', ceTaskId: null as string | null};
    api.get.and.callFake((path: string) => {
      if (path.endsWith('/runs')) return of(response([{...run}]));
      if (path.endsWith('/analyses') && run.status === 'COMPLETED') {
        return of(response([{id: 1, codeAnalysisRunId: 6, triggerSource: 'STANDALONE',
          lifecycleStatus: 'COMPLETED', qualityGateStatus: 'PASSED', analysisId: 'analysis-7'}]));
      }
      return of(response([]));
    });
    const refresh = () => {
      view.load();
      fixture.detectChanges();
      return fixture.nativeElement.textContent;
    };
    expect(refresh()).toContain('Compute Engine task ID: Not recorded');
    run.status = 'SUBMITTED';
    run.ceTaskId = 'ce-7';
    expect(refresh()).toContain('SUBMITTED');
    expect(fixture.nativeElement.textContent).toContain('Compute Engine task ID: ce-7');
    run.status = 'COMPLETED';
    expect(refresh()).toContain('Gate PASSED');
    expect(fixture.nativeElement.textContent).toContain('Independent run #6');
  });

  it('opens the exact gate and separates live findings from historical values', () => {
    configure('DEVELOPER');
    const fixture = TestBed.createComponent(CodeAnalysisComponent);
    fixture.detectChanges();
    const view = fixture.componentInstance;
    view.project = 2;
    view.runs = [{id: 6, projectId: 2, analysisId: 'stored', status: 'COMPLETED'},
      {id: 7, projectId: 2, status: 'RUNNING'}] as typeof view.runs;
    const pending = new Subject<unknown>();
    const section = (rows: unknown[]) => of({success: true, data: {rows, total: rows.length, more: false}});
    api.get.and.callFake((url: string) => {
      if (url.endsWith('/GATE?page=1')) return section([{metricKey: 'new_violations', actualValue: '0', comparator: 'GT', errorThreshold: '0'}]);
      if (url.endsWith('/ISSUES?page=1')) return pending;
      if (url.endsWith('/FILES?page=1')) return section([{path: 'X.java', key: 'app:X.java', coverage: '0.0', uncovered_lines: '2'}]);
      if (url.includes('/LINES?')) return section([{line: '17', uncovered: 'true', duplicated: 'true'}]);
      if (url.includes('/HISTORY?')) return section([{date: '2026-12-29T09:18:27+0000', coverage: '0.0'}]);
      return section([]);
    });
    const root: HTMLElement = fixture.nativeElement;
    const click = (name: string) => {
      Array.from(root.querySelectorAll('button')).find(button => button.textContent?.trim() === name)!.click();
      fixture.detectChanges();
    };
    fixture.detectChanges();
    expect(root.textContent).not.toContain('View report #7');
    click('View report #6');
    expect(api.get).toHaveBeenCalledWith('/code-analysis/projects/2/runs/6/report/GATE?page=1');
    expect(root.textContent).toContain('Failure threshold > 0');
    click('Open issues');
    expect(root.textContent).toContain('Loading report');
    click('Coverage and duplication');
    pending.error({status: 502});
    fixture.detectChanges();
    expect(root.textContent).toContain('Current SonarQube project data');
    expect(root.textContent).toContain('Coverage 0.0%');
    click('View lines');
    expect(api.get).toHaveBeenCalledWith('/code-analysis/projects/2/runs/6/report/LINES?page=1&file=app%3AX.java&linePage=1');
    expect(root.textContent).toContain('Line 17');
    click('Project history');
    expect(root.querySelector('tbody')?.textContent).toContain('0.0%');
    click('Security hotspots');
    expect(root.textContent).toContain('No results reported');
    api.get.and.returnValue(throwError(() => ({status: 403})));
    click('Open issues');
    expect(root.textContent).toContain('do not have access');
    api.get.and.returnValue(section([{severity: 'MAJOR', type: 'BUG', message: 'Check this', path: 'X.java', line: '12'}]));
    click('Retry');
    expect(root.textContent).toContain('Check this');
    expect(root.textContent).toContain('line 12');
  });

  it('keeps the selected project result and separates completion from gate failure', () => {
    configure('DEVELOPER');
    const fixture = TestBed.createComponent(CodeAnalysisComponent);
    fixture.detectChanges();
    const old = new Subject<unknown>();
    api.get.and.callFake((path: string) => path.includes('/1/runs') ? old : of(response([])));
    const view = fixture.componentInstance;
    view.project = 1;
    view.changeProject();
    view.project = 2;
    view.changeProject();
    view.results = [{id: 2, lifecycleStatus: 'COMPLETED', qualityGateStatus: 'FAILED'}] as typeof view.results;
    old.error({status: 403});
    fixture.detectChanges();
    expect(view.error).toBe('');
    expect(fixture.nativeElement.textContent).toContain('Processing COMPLETED');
    expect(fixture.nativeElement.textContent).toContain('Gate FAILED');
    expect(fixture.nativeElement.textContent).not.toContain('Independent analysis');
  });

  it('restricts approval to administrators, clears submitted keys and discards stale inventory', () => {
    configure();
    const stale = new Subject<unknown>();
    api.get.and.callFake((path: string) => {
      if (path === '/containers/engines') return of(response([{id: 1, status: 'PENDING_APPROVAL'}]));
      if (path.endsWith('/1/images')) return stale;
      return of(response([]));
    });
    const fixture = TestBed.createComponent(ContainerManagementComponent);
    fixture.detectChanges();
    const view = fixture.componentInstance;
    expect(fixture.nativeElement.textContent).toContain('Approve destination');
    expect(fixture.nativeElement.textContent).not.toContain('Inspect inventory');
    expect(fixture.nativeElement.querySelector('form button.btn-primary').disabled).toBeTrue();
    api.post.and.returnValue(throwError(() => ({status: 403})));
    Object.assign(view.form, {name: 'Engine', endpointUrl: 'https://example.test', caCert: 'ca', clientCert: 'cert', clientKey: 'fixture'});
    view.save(false);
    expect(view.form.clientKey).toBe('');
    expect(view.engineError).toContain('failed');
    view.inventory(1);
    view.inventory(2);
    stale.next(response([{id: 'old'}]));
    stale.complete();
    expect(view.images).toEqual([]);
    expect(view.engine).toBe(2);
  });

  it('shows distinct verification states without Engine controls for project readers', () => {
    configure('DEVELOPER');
    const fixture = TestBed.createComponent(ContainerManagementComponent);
    fixture.detectChanges();
    const view = fixture.componentInstance;
    view.project = 1;
    view.publications = Object.keys(view.states).map((state, attemptId) => ({state, attemptId})) as typeof view.publications;
    fixture.detectChanges();
    const text = fixture.nativeElement.textContent;
    for (const label of Object.values(view.states)) expect(text).toContain(label);
    expect(text).not.toContain('Docker Engines');
    expect(text).not.toMatch(/Start container|Stop container|View logs/);
  });
});
