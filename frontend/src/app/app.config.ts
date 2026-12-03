import { ApplicationConfig, inject, provideAppInitializer } from '@angular/core';
import { provideRouter } from '@angular/router';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { routes } from './app.routes';
import { jwtInterceptor } from './core/interceptors/jwt.interceptor';
import { errorInterceptor } from './core/interceptors/error.interceptor';
import { KeycloakService } from './core/auth/keycloak.service';
import { AuthStateService } from './core/auth/auth-state.service';
import { ApiResponse } from './shared/models/api.model';
import { SessionContext } from './shared/models/auth.model';
import { APP_ROLES } from './shared/models/role.model';

export const appConfig: ApplicationConfig = {
  providers: [
    provideRouter(routes),
    provideHttpClient(withInterceptors([jwtInterceptor, errorInterceptor])),
    KeycloakService,
    provideAppInitializer(() => {
      const keycloak = inject(KeycloakService);
      const authState = inject(AuthStateService);
      const http = inject(HttpClient);
      return keycloak.initFromAssets().then(async (authenticated) => {
        if (!authenticated || window.location.pathname === '/register-admin') {
          return;
        }
        try {
          const requestedRole = APP_ROLES.find(
            (role) => role === sessionStorage.getItem('neuroforge.requestedRole')
          );
          const url = new URL(`${keycloak.getApiBaseUrl()}/auth/me`);
          if (requestedRole) {
            url.searchParams.set('requestedRole', requestedRole);
          }
          const result = await firstValueFrom(
            http.get<ApiResponse<SessionContext>>(url.toString())
          );
          if (result.data) {
            authState.setSession(result.data);
          }
          authState.setInitializationError(null);
          sessionStorage.removeItem('neuroforge.requestedRole');
        } catch (error) {
          authState.clearSession();
          authState.setInitializationError(
            'Your identity could not be matched to an active NeuroForge account. Contact an administrator if you need access.'
          );
          console.error('Authenticated user profile could not be loaded from the API', error);
        }
      }).catch((error: unknown) => {
        authState.setInitializationError('Authentication service could not be initialized.');
        console.error('Keycloak initialization failed', error);
      });
    })
  ]
};