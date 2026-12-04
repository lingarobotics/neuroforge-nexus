import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { Milestone2ApiService } from '../../../core/services/milestone2-api.service';
import { ProjectDto } from '../../../shared/models/auth.model';
import { SprintDto } from '../../../shared/models/milestone2.model';

@Component({
  selector: 'app-sprint-list',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './sprint-list.component.html',
  styleUrl: './sprint-list.component.css'
})
export class SprintListComponent implements OnInit {
  readonly authState = inject(AuthStateService);
  private readonly m2Api = inject(Milestone2ApiService);

  projects: ProjectDto[] = [];
  activeSprints: SprintDto[] = [];
  completedSprints: SprintDto[] = [];
  selectedProjectId: number | null = null;

  // Create Sprint Form
  createProjectId: number | null = null;
  sprintName = '';
  sprintGoal = '';
  startDate = '';
  endDate = '';

  isLoading = false;
  isSubmitting = false;
  errorMessage = '';
  successMessage = '';

  get userRoles(): string[] {
    return this.authState.getRoles();
  }

  get canManageSprints(): boolean {
    return this.userRoles.includes('ADMIN') || this.userRoles.includes('PROJECT_MANAGER');
  }

  get filteredActiveSprints(): SprintDto[] {
    if (!this.selectedProjectId) return this.activeSprints;
    return this.activeSprints.filter(s => s.projectId === this.selectedProjectId);
  }

  get filteredCompletedSprints(): SprintDto[] {
    if (!this.selectedProjectId) return this.completedSprints;
    return this.completedSprints.filter(s => s.projectId === this.selectedProjectId);
  }

  get activeProjects(): ProjectDto[] {
    return this.projects.filter(p => p.status === 'ACTIVE');
  }

  ngOnInit(): void {
    this.loadData();
  }

  loadData(): void {
    this.isLoading = true;
    this.errorMessage = '';

    this.m2Api.getProjects().subscribe({
      next: (res) => {
        this.projects = res.data ?? [];
        if (!this.createProjectId && this.activeProjects.length > 0) {
          this.createProjectId = this.activeProjects[0].id;
        }
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to load projects.';
      }
    });

    this.m2Api.getActiveSprints().subscribe({
      next: (res) => {
        this.activeSprints = res.data ?? [];
        this.isLoading = false;
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to load active sprints.';
        this.isLoading = false;
      }
    });

    this.m2Api.getCompletedSprints().subscribe({
      next: (res) => {
        this.completedSprints = res.data ?? [];
      },
      error: () => {
        // Handled alongside active sprints error if needed
      }
    });
  }

  createSprint(): void {
    this.errorMessage = '';
    this.successMessage = '';
    if (!this.createProjectId) {
      this.errorMessage = 'Please select an active project.';
      return;
    }
    if (!this.sprintName.trim() || !this.sprintGoal.trim() || !this.startDate || !this.endDate) {
      this.errorMessage = 'All sprint fields are required.';
      return;
    }
    if (this.endDate <= this.startDate) {
      this.errorMessage = 'End date must be after start date.';
      return;
    }

    this.isSubmitting = true;
    this.m2Api.createSprint(this.createProjectId, {
      name: this.sprintName.trim(),
      goal: this.sprintGoal.trim(),
      startDate: this.startDate,
      endDate: this.endDate
    }).subscribe({
      next: (res) => {
        if (res.data) {
          this.activeSprints = [res.data, ...this.activeSprints];
          this.sprintName = '';
          this.sprintGoal = '';
          this.startDate = '';
          this.endDate = '';
          this.successMessage = 'Sprint created successfully.';
        }
        this.isSubmitting = false;
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to create sprint.';
        this.isSubmitting = false;
      }
    });
  }
}
