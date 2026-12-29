import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { NEVER, of } from 'rxjs';
import { routes } from './app.routes';
import { AuthStateService } from './core/auth/auth-state.service';
import { KeycloakService } from './core/auth/keycloak.service';
import { POST_LOGIN_REDIRECT_KEY } from './core/guards/auth.guard';
import { ApiClientService } from './core/services/api-client.service';
import { LoginComponent } from './features/authentication/login/login.component';
import { UnauthorizedComponent } from './features/authentication/unauthorized/unauthorized.component';
import { CicdDashboardComponent } from './features/cicd/cicd-dashboard/cicd-dashboard.component';
import { AppRole } from './shared/models/role.model';

describe('CI/CD callback routing', () => {
  const callback = '/cicd?installation_id=777&setup_action=install&state=router%2Btest';
  let api: jasmine.SpyObj<ApiClientService>;

  function configureRouter(roles?: AppRole[]) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes),
        { provide: ApiClientService, useValue: api },
        { provide: KeycloakService, useValue: jasmine.createSpyObj('KeycloakService', ['login']) }
      ]
    });
    if (roles) {
      TestBed.inject(AuthStateService).setSession({
        userId: 'employee', keycloakSubject: 'subject', name: 'Employee', email: 'user@example.test',
        roles, activeRole: roles[0] ?? 'DEVELOPER', selectedRoleMatch: true, employmentStatus: 'ACTIVE'
      });
    }
    return RouterTestingHarness.create();
  }

  beforeEach(() => {
    sessionStorage.removeItem(POST_LOGIN_REDIRECT_KEY);
    api = jasmine.createSpyObj<ApiClientService>('ApiClientService', ['get', 'post']);
    api.get.and.returnValue(of({
      success: true, message: 'ok', data: [], timestamp: '2026-12-21T00:00:00Z', requestId: 'test'
    }));
    // Keep the callback pending so the dashboard has not yet cleared the query string.
    api.post.and.returnValue(NEVER);
  });

  it('routes project readers to M3 history and keeps Engine management hidden', async () => {
    const harness = await configureRouter(['DEVELOPER']);
    await harness.navigateByUrl('/code-analysis');
    expect(harness.routeNativeElement?.textContent).toContain('Code Analysis');
    await harness.navigateByUrl('/containers');
    expect(harness.routeNativeElement?.textContent).toContain('Container Management');
    expect(harness.routeNativeElement?.textContent).not.toContain('Register a secure Engine');
  });

  afterEach(() => sessionStorage.removeItem(POST_LOGIN_REDIRECT_KEY));

  it('preserves the callback at login and resumes it once after authentication', async () => {
    const signedOut = await configureRouter();
    await signedOut.navigateByUrl(callback, LoginComponent);
    expect(TestBed.inject(Router).url).toBe('/login');
    expect(sessionStorage.getItem(POST_LOGIN_REDIRECT_KEY)).toBe(callback);
    expect(api.post).not.toHaveBeenCalled();

    // A Keycloak return reloads the app at /login in the same browser tab.
    TestBed.resetTestingModule();
    const signedIn = await configureRouter(['ADMIN']);
    await signedIn.navigateByUrl('/login');
    await signedIn.fixture.whenStable();
    signedIn.detectChanges();
    expect(TestBed.inject(Router).url).toBe(callback);
    expect(signedIn.routeDebugElement?.componentInstance).toBeInstanceOf(CicdDashboardComponent);
    expect(sessionStorage.getItem(POST_LOGIN_REDIRECT_KEY)).toBeNull();
    expect(api.post).toHaveBeenCalledOnceWith('/cicd/github/installations/callback', {
      installationId: 777, setupAction: 'install', stateToken: 'router+test'
    });
  });

  it('does not save an ordinary signed-out visit as a GitHub callback', async () => {
    const harness = await configureRouter();
    await harness.navigateByUrl('/cicd', LoginComponent);
    expect(sessionStorage.getItem(POST_LOGIN_REDIRECT_KEY)).toBeNull();
  });

  it('denies a restored callback when the session has no allowed role', async () => {
    sessionStorage.setItem(POST_LOGIN_REDIRECT_KEY, callback);
    const harness = await configureRouter([]);
    await harness.navigateByUrl('/login');
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(TestBed.inject(Router).url).toBe('/unauthorized');
    expect(harness.routeDebugElement?.componentInstance).toBeInstanceOf(UnauthorizedComponent);
    expect(sessionStorage.getItem(POST_LOGIN_REDIRECT_KEY)).toBeNull();
    expect(api.get).not.toHaveBeenCalled();
    expect(api.post).not.toHaveBeenCalled();
  });

  const allowedRoles: AppRole[] = ['ADMIN', 'PROJECT_MANAGER', 'DEVELOPER', 'TESTER', 'DEVOPS_ENGINEER'];
  for (const role of allowedRoles) {
    it(`allows ${role} to open the CI/CD dashboard`, async () => {
      const harness = await configureRouter([role]);
      await harness.navigateByUrl('/cicd', CicdDashboardComponent);
      expect(TestBed.inject(Router).url).toBe('/cicd');
    });
  }
});
