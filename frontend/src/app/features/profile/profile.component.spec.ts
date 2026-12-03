import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { AuthStateService } from '../../core/auth/auth-state.service';
import { KeycloakService } from '../../core/auth/keycloak.service';
import { ProfileComponent } from './profile.component';

describe('ProfileComponent', () => {
  let component: ProfileComponent;
  let keycloak: jasmine.SpyObj<KeycloakService>;
  let route: { snapshot: { queryParamMap: ReturnType<typeof convertToParamMap> } };

  beforeEach(() => {
    keycloak = jasmine.createSpyObj<KeycloakService>('KeycloakService', ['changePassword']);
    keycloak.changePassword.and.returnValue(Promise.resolve());
    route = { snapshot: { queryParamMap: convertToParamMap({}) } };

    TestBed.configureTestingModule({
      providers: [
        { provide: AuthStateService, useValue: jasmine.createSpyObj<AuthStateService>('AuthStateService', ['getSession']) },
        { provide: KeycloakService, useValue: keycloak },
        { provide: ActivatedRoute, useValue: route }
      ]
    });
    component = TestBed.runInInjectionContext(() => new ProfileComponent());
  });

  it('initiates Keycloak-hosted password change from the profile page', async () => {
    await component.changePassword();

    expect(keycloak.changePassword).toHaveBeenCalled();
    expect(component.passwordErrorMessage).toBe('');
  });

  it('shows a status message when returning from a completed Keycloak password change', () => {
    route.snapshot.queryParamMap = convertToParamMap({ kc_action_status: 'success' });

    component.ngOnInit();

    expect(component.passwordStatusMessage).toBe('Your password has been updated.');
  });
});
