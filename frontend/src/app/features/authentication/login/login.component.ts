import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { KeycloakService } from '../../../core/auth/keycloak.service';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { POST_LOGIN_REDIRECT_KEY } from '../../../core/guards/auth.guard';
import { AppRole, ROLE_OPTIONS } from '../../../shared/models/role.model';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './login.component.html',
  styleUrl: './login.component.css'
})
export class LoginComponent implements OnInit {
  private keycloak = inject(KeycloakService);
  private authState = inject(AuthStateService);
  private router = inject(Router);

  readonly roleOptions = ROLE_OPTIONS;

  loginId = '';
  requestedRole: AppRole = 'ADMIN';
  errorMessage = '';
  isLoading = false;

  ngOnInit(): void {
    if (this.authState.isAuthenticated()) {
      const target = this.consumePostLoginRedirect();
      void this.router.navigateByUrl(target ?? '/dashboard');
    }
  }

  private consumePostLoginRedirect(): string | null {
    try {
      const raw = sessionStorage.getItem(POST_LOGIN_REDIRECT_KEY);
      sessionStorage.removeItem(POST_LOGIN_REDIRECT_KEY);
      if (raw && raw.startsWith('/cicd') && !raw.startsWith('//')) {
        return raw;
      }
    } catch {
      // Ignore storage access errors
    }
    return null;
  }

  async onSubmit(): Promise<void> {
    if (!this.loginId.trim() || !this.requestedRole) {
      this.errorMessage = 'Please enter your login ID/email and select a role.';
      return;
    }

    this.errorMessage = '';
    this.isLoading = true;

    try {
      await this.keycloak.login(this.requestedRole, this.loginId.trim());
    } catch (error) {
      this.errorMessage = 'Unable to start secure sign-in. Please try again.';
      console.error('Unable to redirect to Keycloak', error);
      this.isLoading = false;
    }
  }
}