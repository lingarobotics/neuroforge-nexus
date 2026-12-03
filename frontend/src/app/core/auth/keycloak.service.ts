import { inject, Injectable } from '@angular/core';
import { BehaviorSubject } from 'rxjs';
import Keycloak from 'keycloak-js';
import { AppRole } from '../../shared/models/role.model';
import { AuthStateService } from './auth-state.service';

export interface KeycloakConfig {
  url: string;
  realm: string;
  clientId: string;
}

interface RuntimeConfig {
  keycloak: KeycloakConfig;
  api: {
    baseUrl: string;
  };
}

@Injectable({
  providedIn: 'root'
})
export class KeycloakService {
  private readonly authState = inject(AuthStateService);
  private keycloakInstance: Keycloak | null = null;
  private authenticatedSubject = new BehaviorSubject<boolean>(false);
  private tokenSubject = new BehaviorSubject<string | null>(null);
  private apiBaseUrl = '';

  readonly authenticated$ = this.authenticatedSubject.asObservable();
  readonly token$ = this.tokenSubject.asObservable();

  constructor() {}

  async initFromAssets(): Promise<boolean> {
    const response = await fetch('/assets/config.json', { cache: 'no-store' });
    if (!response.ok) {
      throw new Error(`Unable to load application configuration (${response.status})`);
    }
    const config = await response.json() as RuntimeConfig;
    this.apiBaseUrl = config.api.baseUrl.replace(/\/$/, '');
    this.keycloakInstance = new Keycloak(config.keycloak);
    const authenticated = await this.keycloakInstance.init({
      onLoad: 'check-sso',
      pkceMethod: 'S256',
      silentCheckSsoRedirectUri: window.location.origin + '/assets/silent-check-sso.html',
      responseMode: 'query',
      checkLoginIframe: false
    });
    this.authenticatedSubject.next(authenticated);
    this.tokenSubject.next(authenticated ? this.keycloakInstance.token ?? null : null);
    return authenticated;
  }

  getApiBaseUrl(): string {
    return this.apiBaseUrl;
  }

  async login(requestedRole?: AppRole, loginHint?: string, redirectUri?: string): Promise<void> {
    if (!this.keycloakInstance) {
      throw new Error('Keycloak not initialized');
    }
    if (requestedRole) {
      sessionStorage.setItem('neuroforge.requestedRole', requestedRole);
    } else {
      sessionStorage.removeItem('neuroforge.requestedRole');
    }
    await this.keycloakInstance.login({
      loginHint,
      redirectUri: redirectUri ?? window.location.origin + '/login'
    });
  }

  async changePassword(): Promise<void> {
    if (!this.keycloakInstance) {
      throw new Error('Keycloak not initialized');
    }

    await this.keycloakInstance.login({
      action: 'UPDATE_PASSWORD',
      redirectUri: window.location.origin + '/profile'
    });
  }

  clearLocalState(): void {
    this.authState.clearSession();
    this.authenticatedSubject.next(false);
    this.tokenSubject.next(null);
  }

  logout(): void {
    this.clearLocalState();
    if (!this.keycloakInstance) {
      return;
    }
    void this.keycloakInstance.logout({
      redirectUri: window.location.origin + '/login'
    });
  }

  getToken(): string | null {
    return this.keycloakInstance?.token ?? null;
  }

  isAuthenticated(): boolean {
    return this.authenticatedSubject.value;
  }

  async updateToken(): Promise<boolean> {
    if (!this.keycloakInstance) {
      return false;
    }
    const refreshed = await this.keycloakInstance.updateToken(30);
    this.tokenSubject.next(this.keycloakInstance.token ?? null);
    return refreshed;
  }
}
