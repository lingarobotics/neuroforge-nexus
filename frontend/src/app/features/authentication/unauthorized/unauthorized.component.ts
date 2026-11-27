import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';

@Component({
  selector: 'app-unauthorized',
  standalone: true,
  imports: [CommonModule],
  template: `
    <div class="page-container">
      <div class="card" style="max-width: 480px; margin: 0 auto;">
        <h1 style="color: #991b1b;">Access Denied</h1>
        <p>You do not have permission to access this page.</p>
        <p>
          Your current role may not be authorized for this operation.
          Role-based authorization is enforced by the backend.
        </p>
        <button class="btn btn-outline" (click)="goHome()">Back to Dashboard</button>
      </div>
    </div>
  `,
  styles: []
})
export class UnauthorizedComponent {
  goHome(): void {
    window.location.href = '/dashboard';
  }
}