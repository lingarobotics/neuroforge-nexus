import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthStateService } from '../auth/auth-state.service';
import { AppRole } from '../../shared/models/role.model';

export const roleGuard =
  (allowedRoles: AppRole[]): CanActivateFn =>
  () => {
    const authState = inject(AuthStateService);
    const router = inject(Router);

    if (!authState.isAuthenticated()) {
      return router.parseUrl('/login');
    }

    const userRoles = authState.getRoles();
    const hasAccess = allowedRoles.some((role) => userRoles.includes(role));

    if (hasAccess) {
      return true;
    }

    // Role-based route guards are UX convenience only.
    // The backend enforces authorization independently.
    return router.parseUrl('/unauthorized');
  };