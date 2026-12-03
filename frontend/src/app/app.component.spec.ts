import { TestBed } from '@angular/core/testing';
import { AuthStateService } from './core/auth/auth-state.service';
import { KeycloakService } from './core/auth/keycloak.service';
import { AppComponent } from './app.component';

describe('AppComponent logout dialog', () => {
  it('waits for confirmation before ending the identity-provider session', () => {
    const keycloak = jasmine.createSpyObj<KeycloakService>('KeycloakService', ['logout']);
    TestBed.configureTestingModule({
      providers: [
        { provide: KeycloakService, useValue: keycloak },
        AuthStateService
      ]
    });
    const component = TestBed.runInInjectionContext(() => new AppComponent());

    component.onLogout();
    expect(component.showLogoutDialog).toBeTrue();
    expect(keycloak.logout).not.toHaveBeenCalled();

    component.confirmLogout();

    expect(component.showLogoutDialog).toBeFalse();
    expect(keycloak.logout).toHaveBeenCalled();
  });
});
