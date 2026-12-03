import { HttpRequest, HttpResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { firstValueFrom, of } from 'rxjs';
import { KeycloakService } from '../auth/keycloak.service';
import { jwtInterceptor } from './jwt.interceptor';

describe('jwtInterceptor', () => {
  const apiBaseUrl = 'https://api.example.test/api/v1';
  let keycloak: jasmine.SpyObj<KeycloakService>;
  let router: jasmine.SpyObj<Router>;

  beforeEach(() => {
    keycloak = jasmine.createSpyObj<KeycloakService>(
      'KeycloakService',
      ['getApiBaseUrl', 'updateToken', 'getToken', 'clearLocalState']
    );
    router = jasmine.createSpyObj<Router>('Router', ['navigate']);
    keycloak.getApiBaseUrl.and.returnValue(apiBaseUrl);
    keycloak.updateToken.and.returnValue(Promise.resolve(false));
    keycloak.getToken.and.returnValue(null);

    TestBed.configureTestingModule({
      providers: [
        { provide: KeycloakService, useValue: keycloak },
        { provide: Router, useValue: router }
      ]
    });
  });

  it('forwards public recovery and invitation registration without refreshing a token', async () => {
    const next = jasmine.createSpy('next').and.returnValue(of(new HttpResponse({ status: 202 })));
    const endpoints = [
      '/auth/forgot-password',
      '/auth/admin-transfer-registration'
    ];

    for (const endpoint of endpoints) {
      const request = new HttpRequest('POST', `${apiBaseUrl}${endpoint}`, {});
      await firstValueFrom(
        TestBed.runInInjectionContext(() => jwtInterceptor(request, next))
      );
    }

    expect(next).toHaveBeenCalledTimes(endpoints.length);
    expect(keycloak.updateToken).not.toHaveBeenCalled();
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('does not exempt the removed public employee registration endpoint', async () => {
    const next = jasmine.createSpy('next').and.returnValue(of(new HttpResponse({ status: 401 })));
    const request = new HttpRequest('POST', `${apiBaseUrl}/auth/register`, {});

    await firstValueFrom(
      TestBed.runInInjectionContext(() => jwtInterceptor(request, next))
    );

    expect(keycloak.updateToken).toHaveBeenCalled();
    expect(next).toHaveBeenCalled();
  });

  it('continues to refresh and attach a token for protected API requests', async () => {
    keycloak.getToken.and.returnValue('test-token');
    const next = jasmine.createSpy('next').and.returnValue(of(new HttpResponse({ status: 200 })));
    const request = new HttpRequest('GET', `${apiBaseUrl}/auth/me`);

    await firstValueFrom(
      TestBed.runInInjectionContext(() => jwtInterceptor(request, next))
    );

    expect(keycloak.updateToken).toHaveBeenCalled();
    expect(next.calls.mostRecent().args[0].headers.get('Authorization')).toBe('Bearer test-token');
  });
});
