import { inject } from '@angular/core';
import {
  CanActivateFn,
  CanActivateChildFn,
  Router
} from '@angular/router';
import { AuthStateService } from '../auth/auth-state.service';

export const POST_LOGIN_REDIRECT_KEY = 'neuroforge.postLoginRedirect';

function isGitHubCallbackUrl(url: string): boolean {
  if (!url || !url.startsWith('/cicd') || url.startsWith('//')) {
    return false;
  }
  const queryIndex = url.indexOf('?');
  if (queryIndex < 0) {
    return false;
  }
  const params = new URLSearchParams(url.slice(queryIndex + 1));
  return (
    params.has('installation_id') ||
    params.has('setup_action') ||
    params.has('state') ||
    params.has('error')
  );
}

function handleUnauthenticated(router: Router, targetUrl?: string) {
  if (targetUrl && isGitHubCallbackUrl(targetUrl)) {
    try {
      sessionStorage.setItem(POST_LOGIN_REDIRECT_KEY, targetUrl);
    } catch {
      // Ignore storage access errors
    }
  }
  return router.parseUrl('/login');
}

export const authGuard: CanActivateFn = (_route, state) => {
  const authState = inject(AuthStateService);
  const router = inject(Router);

  if (authState.isAuthenticated()) {
    return true;
  }

  return handleUnauthenticated(router, state?.url);
};

export const authGuardChild: CanActivateChildFn = (_childRoute, state) => {
  const authState = inject(AuthStateService);
  const router = inject(Router);

  if (authState.isAuthenticated()) {
    return true;
  }

  return handleUnauthenticated(router, state?.url);
};