import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { AuthStateService } from '../../core/auth/auth-state.service';

@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [CommonModule, RouterLink],
  templateUrl: './dashboard.component.html',
  styleUrl: './dashboard.component.css'
})
export class DashboardComponent {
  readonly authState = inject(AuthStateService);

  get session() {
    return this.authState.getSession();
  }

  get userRoles(): string[] {
    return this.authState.getRoles();
  }

  get isRoleMatch(): boolean {
    return this.authState.isSelectedRoleMatch();
  }

  canAccessAdmin(): boolean {
    return this.userRoles.includes('ADMIN');
  }

  canAccessProjectManagement(): boolean {
    return this.userRoles.includes('ADMIN') || this.userRoles.includes('PROJECT_MANAGER');
  }

  canAccessProjects(): boolean {
    return this.userRoles.length > 0;
  }
}