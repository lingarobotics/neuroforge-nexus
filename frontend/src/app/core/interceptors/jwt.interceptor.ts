import { inject } from '@angular/core';
import {
  HttpInterceptorFn,
  HttpRequest,
  HttpHandlerFn,
  HttpEvent
} from '@angular/common/http';
import { Router } from '@angular/router';
import { catchError, from, Observable, switchMap, throwError } from 'rxjs';
import { KeycloakService } from '../auth/keycloak.service';

export const jwtInterceptor: HttpInterceptorFn = (
  req: HttpRequest<unknown>,
  next: HttpHandlerFn
): Observable<HttpEvent<unknown>> => {
  const keycloak = inject(KeycloakService);
  const router = inject(Router);
  const apiBaseUrl = keycloak.getApiBaseUrl();

  if (!apiBaseUrl || !req.url.startsWith(apiBaseUrl)) {
    return next(req);
  }

  const publicAuthEndpoints = [
    `${apiBaseUrl}/auth/forgot-password`,
    `${apiBaseUrl}/auth/admin-transfer-registration`
  ];
  if (publicAuthEndpoints.includes(req.url)) {
    return next(req);
  }

  return from(keycloak.updateToken()).pipe(
    catchError((error: unknown) => {
      keycloak.clearLocalState();
      void router.navigate(['/login']);
      return throwError(() => error);
    }),
    switchMap(() => {
      const token = keycloak.getToken();
      return next(token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req);
    })
  );
};
