import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { KeycloakService } from '../../../core/auth/keycloak.service';
import { LoginComponent } from './login.component';

describe('LoginComponent', () => {
  it('renders the approved branded sign-in fields and registration guidance', () => {
    const keycloak = jasmine.createSpyObj<KeycloakService>('KeycloakService', ['login']);
    const authState = jasmine.createSpyObj<AuthStateService>('AuthStateService', ['isAuthenticated']);
    authState.isAuthenticated.and.returnValue(false);
    TestBed.configureTestingModule({
      imports: [LoginComponent],
      providers: [
        { provide: KeycloakService, useValue: keycloak },
        { provide: AuthStateService, useValue: authState },
        provideRouter([])
      ]
    });

    const fixture = TestBed.createComponent(LoginComponent);
    fixture.detectChanges();

    const input: HTMLInputElement = fixture.nativeElement.querySelector('#loginId');
    const roleSelect: HTMLSelectElement = fixture.nativeElement.querySelector('#requestedRole');
    expect(fixture.nativeElement.textContent).toContain('NeuroForge Nexus');
    expect(input.labels?.[0]?.textContent).toContain('Login ID or email');
    expect(Array.from(roleSelect.options).map(option => option.value)).toEqual([
      'ADMIN',
      'PROJECT_MANAGER',
      'DEVELOPER',
      'TESTER',
      'DEVOPS_ENGINEER'
    ]);
    expect(fixture.nativeElement.textContent).toContain('Sign in');
    expect(fixture.nativeElement.textContent).toContain(
      "Don't have an account? Contact your administrator."
    );
    expect(fixture.nativeElement.querySelector('input[type="password"]')).toBeNull();
  });

  it('starts the existing Keycloak login flow with the selected role and login hint', async () => {
    const keycloak = jasmine.createSpyObj<KeycloakService>('KeycloakService', ['login']);
    const authState = jasmine.createSpyObj<AuthStateService>('AuthStateService', ['isAuthenticated']);
    const router = jasmine.createSpyObj<Router>('Router', ['navigateByUrl']);
    keycloak.login.and.returnValue(Promise.resolve());
    authState.isAuthenticated.and.returnValue(false);
    TestBed.configureTestingModule({
      providers: [
        { provide: KeycloakService, useValue: keycloak },
        { provide: AuthStateService, useValue: authState },
        { provide: Router, useValue: router }
      ]
    });
    const component = TestBed.runInInjectionContext(() => new LoginComponent());
    component.loginId = 'developer@example.test';
    component.requestedRole = 'DEVELOPER';

    await component.onSubmit();

    expect(keycloak.login).toHaveBeenCalledWith('DEVELOPER', 'developer@example.test');
  });

  it('does not start sign-in when the login identifier is blank', async () => {
    const keycloak = jasmine.createSpyObj<KeycloakService>('KeycloakService', ['login']);
    const authState = jasmine.createSpyObj<AuthStateService>('AuthStateService', ['isAuthenticated']);
    const router = jasmine.createSpyObj<Router>('Router', ['navigateByUrl']);
    authState.isAuthenticated.and.returnValue(false);
    TestBed.configureTestingModule({
      providers: [
        { provide: KeycloakService, useValue: keycloak },
        { provide: AuthStateService, useValue: authState },
        { provide: Router, useValue: router }
      ]
    });
    const component = TestBed.runInInjectionContext(() => new LoginComponent());

    await component.onSubmit();

    expect(keycloak.login).not.toHaveBeenCalled();
    expect(component.errorMessage).toContain('login ID/email');
  });

  it('redirects to dashboard when already authenticated', async () => {
    sessionStorage.clear();
    const keycloak = jasmine.createSpyObj<KeycloakService>('KeycloakService', ['login']);
    const authState = jasmine.createSpyObj<AuthStateService>('AuthStateService', ['isAuthenticated']);
    const router = jasmine.createSpyObj<Router>('Router', ['navigateByUrl']);
    authState.isAuthenticated.and.returnValue(true);
    TestBed.configureTestingModule({
      providers: [
        { provide: KeycloakService, useValue: keycloak },
        { provide: AuthStateService, useValue: authState },
        { provide: Router, useValue: router }
      ]
    });
    const component = TestBed.runInInjectionContext(() => new LoginComponent());

    await component.ngOnInit();

    expect(keycloak.login).not.toHaveBeenCalled();
    expect(router.navigateByUrl).toHaveBeenCalledWith('/dashboard');
  });

  it('restores preserved GitHub callback URL after successful authentication', async () => {
    const callbackUrl = '/cicd?installation_id=777&setup_action=install&state=tok-777';
    sessionStorage.setItem('neuroforge.postLoginRedirect', callbackUrl);
    const keycloak = jasmine.createSpyObj<KeycloakService>('KeycloakService', ['login']);
    const authState = jasmine.createSpyObj<AuthStateService>('AuthStateService', ['isAuthenticated']);
    const router = jasmine.createSpyObj<Router>('Router', ['navigateByUrl']);
    authState.isAuthenticated.and.returnValue(true);
    TestBed.configureTestingModule({
      providers: [
        { provide: KeycloakService, useValue: keycloak },
        { provide: AuthStateService, useValue: authState },
        { provide: Router, useValue: router }
      ]
    });
    const component = TestBed.runInInjectionContext(() => new LoginComponent());

    await component.ngOnInit();

    expect(router.navigateByUrl).toHaveBeenCalledWith(callbackUrl);
    expect(sessionStorage.getItem('neuroforge.postLoginRedirect')).toBeNull();
  });
});
