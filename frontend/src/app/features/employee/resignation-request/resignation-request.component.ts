import { CommonModule } from '@angular/common';
import { Component, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiClientService } from '../../../core/services/api-client.service';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { ResignationRequestDto } from '../../../shared/models/auth.model';

@Component({
  selector: 'app-resignation-request',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './resignation-request.component.html'
})
export class ResignationRequestComponent implements OnInit {
  private readonly api = inject(ApiClientService);
  private readonly authState = inject(AuthStateService);
  requests: ResignationRequestDto[] = [];
  reason = '';
  errorMessage = '';
  successMessage = '';
  isSubmitting = false;

  get canSubmit(): boolean {
    return !this.authState.getRoles().includes('ADMIN');
  }

  ngOnInit(): void {
    this.loadRequests();
  }

  loadRequests(): void {
    this.api.get<ResignationRequestDto[]>('/employees/me/resignation-requests').subscribe({
      next: (response) => this.requests = response.data ?? [],
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to load resignation requests.';
      }
    });
  }

  submit(): void {
    if (!this.canSubmit || !this.reason.trim() || this.isSubmitting) return;
    this.errorMessage = '';
    this.successMessage = '';
    this.isSubmitting = true;
    this.api.post<ResignationRequestDto>('/employees/me/resignation-requests', {
      reason: this.reason.trim()
    }).subscribe({
      next: (response) => {
        if (response.data) this.requests = [response.data, ...this.requests];
        this.reason = '';
        this.successMessage = 'Your resignation request was submitted for administrator review.';
        this.isSubmitting = false;
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to submit resignation request.';
        this.isSubmitting = false;
      }
    });
  }
}
