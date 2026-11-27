import { inject } from '@angular/core';
import {
  HttpInterceptorFn,
  HttpRequest,
  HttpHandlerFn,
  HttpEvent
} from '@angular/common/http';
import { from, Observable, switchMap } from 'rxjs';
import { KeycloakService } from '../auth/keycloak.service';

export const jwtInterceptor: HttpInterceptorFn = (
  req: HttpRequest<any>,
  next: HttpHandlerFn
): Observable<HttpEvent<any>> => {
  const keycloak = inject(KeycloakService);
  if (!req.url.startsWith(keycloak.getApiBaseUrl())) {
    return next(req);
  }
  return from(keycloak.updateToken()).pipe(
    switchMap(() => {
      const token = keycloak.getToken();
      return next(token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req);
    })
  );
};