import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { AuthStateService } from '../../core/auth/auth-state.service';
import { KeycloakService } from '../../core/auth/keycloak.service';
import { UserProfile } from '../../shared/models/auth.model';

@Component({
  selector: 'app-profile',
  standalone: true,
  imports: [CommonModule, RouterLink],
  templateUrl: './profile.component.html',
  styleUrl: './profile.component.css'
})
export class ProfileComponent implements OnInit {
  readonly authState = inject(AuthStateService);
  private readonly keycloak = inject(KeycloakService);
  private readonly route = inject(ActivatedRoute);

  passwordStatusMessage = '';
  passwordErrorMessage = '';
  isChangingPassword = false;

  ngOnInit(): void {
    const actionStatus = this.route.snapshot.queryParamMap.get('kc_action_status');
    if (actionStatus === 'success') {
      this.passwordStatusMessage = 'Your password has been updated.';
    } else if (actionStatus === 'cancelled') {
      this.passwordStatusMessage = 'Password change was cancelled.';
    } else if (actionStatus === 'error') {
      this.passwordErrorMessage = 'Unable to update your password. Please try again.';
    }
  }

  async changePassword(): Promise<void> {
    if (this.isChangingPassword) {
      return;
    }
    this.passwordErrorMessage = '';
    this.passwordStatusMessage = '';
    this.isChangingPassword = true;
    try {
      await this.keycloak.changePassword();
    } catch {
      this.isChangingPassword = false;
      this.passwordErrorMessage = 'Unable to start password change. Please try again.';
    }
  }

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