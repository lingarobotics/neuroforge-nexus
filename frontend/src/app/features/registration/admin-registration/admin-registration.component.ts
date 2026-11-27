import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiClientService } from '../../../core/services/api-client.service';
import { KeycloakService } from '../../../core/auth/keycloak.service';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { Router } from '@angular/router';
import { ApiResponse } from '../../../shared/models/api.model';
import { SessionContext } from '../../../shared/models/auth.model';

@Component({
  selector: 'app-admin-registration',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './admin-registration.component.html',
  styleUrl: './admin-registration.component.css'
})
export class AdminRegistrationComponent implements OnInit {
  private apiClient = inject(ApiClientService);
  private keycloak = inject(KeycloakService);
  private authState = inject(AuthStateService);
  private router = inject(Router);

  email = '';
  errorMessage = '';
  successMessage = '';
  isLoading = false;
  isCompleted = false;

  ngOnInit(): void {
    if (this.keycloak.isAuthenticated()) {
      this.registerCurrentIdentity();
    }
  }

  async onSubmit(): Promise<void> {
    if (!this.email) {
      this.errorMessage = 'Please enter an email address.';
      return;
    }

    this.errorMessage = '';
    this.successMessage = '';
    this.isLoading = true;

    if (this.keycloak.isAuthenticated()) {
      this.registerCurrentIdentity();
      return;
    }
    try {
      await this.keycloak.login(undefined, this.email.trim(), window.location.origin + '/register-admin');
    } catch (error) {
      this.isLoading = false;
      this.errorMessage = 'Unable to start secure sign-in. Please try again.';
      console.error('Unable to start initial administrator authentication', error);
    }
  }

  private registerCurrentIdentity(): void {
    this.isLoading = true;
    this.apiClient.post<SessionContext>('/auth/admin-registration', {}).subscribe({
      next: (result) => {
        this.isLoading = false;
        if (!result.data) {
          this.errorMessage = 'Registration response did not contain the new administrator profile.';
          return;
        }
        this.authState.setSession(result.data);
        this.isCompleted = true;
        this.successMessage = 'Initial administrator registration completed.';
        void this.router.navigateByUrl('/dashboard');
      },
      error: (error: { error?: { message?: string } }) => {
        this.isLoading = false;
        this.errorMessage = error.error?.message ?? 'Registration failed. Please verify the configured administrator identity.';
      }
    });
  }
}