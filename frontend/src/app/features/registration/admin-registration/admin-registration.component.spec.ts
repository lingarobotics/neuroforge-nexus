import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, Router } from '@angular/router';
import { of } from 'rxjs';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { KeycloakService } from '../../../core/auth/keycloak.service';
import { ApiClientService } from '../../../core/services/api-client.service';
import { SessionContext } from '../../../shared/models/auth.model';
import { AdminRegistrationComponent } from './admin-registration.component';

describe('AdminRegistrationComponent transfer workflow', () => {
  const token = 'A'.repeat(43);
  let component: AdminRegistrationComponent;
  let api: jasmine.SpyObj<ApiClientService>;
  let keycloak: jasmine.SpyObj<KeycloakService>;
  let authState: jasmine.SpyObj<AuthStateService>;
  let router: jasmine.SpyObj<Router>;
  let route: { snapshot: { queryParamMap: ReturnType<typeof convertToParamMap> } };

  beforeEach(() => {
    api = jasmine.createSpyObj<ApiClientService>('ApiClientService', ['post']);
    keycloak = jasmine.createSpyObj<KeycloakService>('KeycloakService', ['isAuthenticated', 'login']);
    authState = jasmine.createSpyObj<AuthStateService>('AuthStateService', ['setSession']);
    router = jasmine.createSpyObj<Router>('Router', ['navigateByUrl']);
    keycloak.login.and.returnValue(Promise.resolve());
    router.navigateByUrl.and.returnValue(Promise.resolve(true));
    route = { snapshot: { queryParamMap: convertToParamMap({ transferToken: token }) } };

    TestBed.configureTestingModule({
      providers: [
        { provide: ApiClientService, useValue: api },
        { provide: KeycloakService, useValue: keycloak },
        { provide: AuthStateService, useValue: authState },
        { provide: Router, useValue: router },
        { provide: ActivatedRoute, useValue: route }
      ]
    });
    component = TestBed.runInInjectionContext(() => new AdminRegistrationComponent());
  });

  it('requests a Keycloak-hosted password setup without sending a password to the backend', () => {
    keycloak.isAuthenticated.and.returnValue(false);
    api.post.and.returnValue(of({
      success: true,
      message: 'Registration processed',
      data: null,
      timestamp: '',
      requestId: ''
    }));
    component.ngOnInit();
    component.transferName = 'New Administrator';
    component.email = 'new-admin@example.test';

    component.submitTransferRegistration();

    expect(api.post).toHaveBeenCalledWith('/auth/admin-transfer-registration', {
      token,
      name: 'New Administrator',
      email: 'new-admin@example.test'
    });
    expect(keycloak.login).not.toHaveBeenCalled();
    expect(component.registrationRequested).toBeTrue();
    expect(component.successMessage).toContain('password setup link');
  });

  it('completes transfer only for an authenticated recipient and updates session state', () => {
    const session: SessionContext = {
      userId: 'ADMIN-00002',
      keycloakSubject: 'recipient-subject',
      name: 'New Administrator',
      email: 'new-admin@example.test',
      roles: ['ADMIN'],
      activeRole: 'ADMIN',
      selectedRoleMatch: true,
      employmentStatus: 'ACTIVE' as const
    };
    keycloak.isAuthenticated.and.returnValue(true);
    api.post.and.returnValue(of({
      success: true,
      message: 'Transfer completed',
      data: session,
      timestamp: '',
      requestId: ''
    }));

    component.ngOnInit();

    expect(api.post).toHaveBeenCalledWith('/admin/transfers/complete', { token });
    expect(authState.setSession).toHaveBeenCalledWith(session);
    expect(router.navigateByUrl).toHaveBeenCalledWith('/dashboard');
  });
});

describe('AdminRegistrationComponent without transfer token', () => {
  let component: AdminRegistrationComponent;
  let api: jasmine.SpyObj<ApiClientService>;
  let keycloak: jasmine.SpyObj<KeycloakService>;
  let route: { snapshot: { queryParamMap: ReturnType<typeof convertToParamMap> } };

  beforeEach(() => {
    api = jasmine.createSpyObj<ApiClientService>('ApiClientService', ['post']);
    keycloak = jasmine.createSpyObj<KeycloakService>('KeycloakService', ['isAuthenticated', 'login']);
    keycloak.isAuthenticated.and.returnValue(false);
    route = { snapshot: { queryParamMap: convertToParamMap({}) } };

    TestBed.configureTestingModule({
      providers: [
        { provide: ApiClientService, useValue: api },
        { provide: KeycloakService, useValue: keycloak },
        { provide: AuthStateService, useValue: jasmine.createSpyObj<AuthStateService>('AuthStateService', ['setSession']) },
        { provide: Router, useValue: jasmine.createSpyObj<Router>('Router', ['navigateByUrl']) },
        { provide: ActivatedRoute, useValue: route }
      ]
    });
    component = TestBed.runInInjectionContext(() => new AdminRegistrationComponent());
    component.ngOnInit();
  });

  it('stays in transfer-required informational state without calling initial-admin endpoints', () => {
    expect(component.transferMode).toBeFalse();
    expect(api.post).not.toHaveBeenCalled();
    expect(keycloak.login).not.toHaveBeenCalled();
  });
});
