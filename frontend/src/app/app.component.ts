import { Component, inject } from '@angular/core';
import { RouterOutlet, RouterLink } from '@angular/router';
import { CommonModule } from '@angular/common';
import { AuthStateService } from './core/auth/auth-state.service';
import { KeycloakService } from './core/auth/keycloak.service';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CommonModule, RouterOutlet, RouterLink],
  templateUrl: './app.component.html',
  styleUrl: './app.component.css'
})
export class AppComponent {
  readonly authState = inject(AuthStateService);
  readonly keycloak = inject(KeycloakService);
  readonly initializationError$ = this.authState.initializationError$;
  showLogoutDialog = false;

  get userName(): string | null {
    const session = this.authState.getSession();
    return session?.name ?? null;
  }

  get userRoles(): string[] {
    return this.authState.getRoles();
  }

  onLogout(): void {
    this.showLogoutDialog = true;
  }

  cancelLogout(): void {
    this.showLogoutDialog = false;
  }

  confirmLogout(): void {
    this.showLogoutDialog = false;
    this.keycloak.logout();
  }
}