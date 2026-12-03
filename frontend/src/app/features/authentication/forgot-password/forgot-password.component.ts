import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiClientService } from '../../../core/services/api-client.service';
import { ForgotPasswordRequest } from '../../../shared/models/auth.model';

@Component({
  selector: 'app-forgot-password',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './forgot-password.component.html',
  styleUrl: '../login/login.component.css'
})
export class ForgotPasswordComponent {
  private readonly api = inject(ApiClientService);

  email = '';
  isLoading = false;
  submitted = false;
  errorMessage = '';
  statusMessage = '';

  onSubmit(): void {
    const trimmed = this.email.trim();
    if (!trimmed) {
      this.errorMessage = 'Please enter your registered email address.';
      return;
    }

    this.errorMessage = '';
    this.statusMessage = '';
    this.isLoading = true;

    const payload: ForgotPasswordRequest = { email: trimmed };
    this.api.post<void>('/auth/forgot-password', payload).subscribe({
      next: (response) => {
        this.isLoading = false;
        this.submitted = true;
        this.statusMessage = response.message
          || 'If an active account exists for that email address, password reset instructions have been sent.';
      },
      error: (error: { error?: { message?: string } }) => {
        this.isLoading = false;
        this.errorMessage = error.error?.message ?? 'Unable to process password reset request. Please check your email format.';
      }
    });
  }
}
