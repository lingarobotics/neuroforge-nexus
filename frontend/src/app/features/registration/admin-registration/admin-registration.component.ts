import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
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
  private route = inject(ActivatedRoute);

  email = '';
  transferName = '';
  transferToken: string | null = null;
  transferMode = false;
  registrationRequested = false;
  errorMessage = '';
  successMessage = '';
  isLoading = false;
  isCompleted = false;

  ngOnInit(): void {
    this.transferToken = this.route.snapshot.queryParamMap.get('transferToken');
    this.transferMode = Boolean(this.transferToken);
    if (this.transferMode && this.keycloak.isAuthenticated()) {
      this.completeTransfer();
    }
  }

  submitTransferRegistration(): void {
    if (!this.transferToken || !this.transferName.trim() || !this.email.trim() || this.isLoading) {
      this.errorMessage = 'Enter your name and the email address that received this invitation.';
      return;
    }
    this.errorMessage = '';
    this.successMessage = '';
    this.isLoading = true;
    this.apiClient.post<void>('/auth/admin-transfer-registration', {
      token: this.transferToken,
      name: this.transferName.trim(),
      email: this.email.trim()
    }).subscribe({
      next: () => {
        this.isLoading = false;
        this.registrationRequested = true;
        this.successMessage = 'A secure password setup link has been sent to the invited email address.';
      },
      error: (error: { error?: { message?: string } }) => {
        this.isLoading = false;
        this.errorMessage = error.error?.message
          ?? 'Unable to register this invitation. If you already have an account, sign in with the invited email.';
      }
    });
  }

  async signInToCompleteTransfer(): Promise<void> {
    if (!this.transferToken || !this.email.trim()) {
      this.errorMessage = 'Enter the email address that received this invitation.';
      return;
    }
    try {
      this.isLoading = true;
      await this.keycloak.login(
        undefined,
        this.email.trim(),
        `${window.location.origin}/register-admin?transferToken=${encodeURIComponent(this.transferToken)}`);
    } catch (error) {
      this.isLoading = false;
      this.errorMessage = 'Unable to start secure sign-in. Please try again.';
      console.error('Unable to start administrator transfer sign-in', error);
    }
  }

  private completeTransfer(): void {
    if (!this.transferToken || this.isLoading) return;
    this.isLoading = true;
    this.apiClient.post<SessionContext>('/admin/transfers/complete', { token: this.transferToken }).subscribe({
      next: (result) => {
        this.isLoading = false;
        if (!result.data) {
          this.errorMessage = 'Transfer response did not contain the new administrator profile.';
          return;
        }
        this.authState.setSession(result.data);
        this.isCompleted = true;
        this.successMessage = 'Administrator access transfer completed.';
        void this.router.navigateByUrl('/dashboard');
      },
      error: (error: { error?: { message?: string } }) => {
        this.isLoading = false;
        this.errorMessage = error.error?.message ?? 'Unable to complete administrator access transfer.';
      }
    });
  }
}