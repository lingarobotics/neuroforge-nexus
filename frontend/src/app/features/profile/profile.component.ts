import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { AuthStateService } from '../../core/auth/auth-state.service';
import { UserProfile } from '../../shared/models/auth.model';

@Component({
  selector: 'app-profile',
  standalone: true,
  imports: [CommonModule, RouterLink],
  templateUrl: './profile.component.html',
  styleUrl: './profile.component.css'
})
export class ProfileComponent {
  readonly authState = inject(AuthStateService);

  get profile(): UserProfile | null {
    const session = this.authState.getSession();
    if (!session) return null;
    return {
      userId: session.userId,
      keycloakSubject: session.keycloakSubject,
      name: session.name,
      email: session.email,
      role: session.activeRole,
      employmentStatus: session.employmentStatus,
      createdAt: '',
      updatedAt: ''
    };
  }
}