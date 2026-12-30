import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import { AuthStateService } from '../auth/auth-state.service';
import { authGuard, POST_LOGIN_REDIRECT_KEY } from './auth.guard';

describe('authGuard', () => {
  let authStateSpy: jasmine.SpyObj<AuthStateService>;
  let router: Router;

  beforeEach(() => {
    sessionStorage.clear();
    authStateSpy = jasmine.createSpyObj<AuthStateService>('AuthStateService', ['isAuthenticated']);
    TestBed.configureTestingModule({
      providers: [
        { provide: AuthStateService, useValue: authStateSpy },
        provideRouter([])
      ]
    });
    router = TestBed.inject(Router);
  });

  it('allows authenticated navigation to GitHub callback URL without storing redirect', () => {
    authStateSpy.isAuthenticated.and.returnValue(true);
    const result = TestBed.runInInjectionContext(() =>
      authGuard(
        {} as ActivatedRouteSnapshot,
        { url: '/cicd?installation_id=12345&setup_action=install&state=tok-1' } as RouterStateSnapshot
      )
    );

    expect(result).toBeTrue();
    expect(sessionStorage.getItem(POST_LOGIN_REDIRECT_KEY)).toBeNull();
  });

  it('preserves GitHub callback URL and query params when unauthenticated', () => {
    authStateSpy.isAuthenticated.and.returnValue(false);
    const callbackUrl = '/cicd?installation_id=12345&setup_action=install&state=tok-1';
    const result = TestBed.runInInjectionContext(() =>
      authGuard({} as ActivatedRouteSnapshot, { url: callbackUrl } as RouterStateSnapshot)
    );

    expect(result instanceof UrlTree).toBeTrue();
    expect(router.serializeUrl(result as UrlTree)).toBe('/login');
    expect(sessionStorage.getItem(POST_LOGIN_REDIRECT_KEY)).toBe(callbackUrl);
  });

  it('redirects ordinary protected routes to /login without storing postLoginRedirect', () => {
    authStateSpy.isAuthenticated.and.returnValue(false);
    const result = TestBed.runInInjectionContext(() =>
      authGuard({} as ActivatedRouteSnapshot, { url: '/sprints/42' } as RouterStateSnapshot)
    );

    expect(result instanceof UrlTree).toBeTrue();
    expect(router.serializeUrl(result as UrlTree)).toBe('/login');
    expect(sessionStorage.getItem(POST_LOGIN_REDIRECT_KEY)).toBeNull();
  });
});
