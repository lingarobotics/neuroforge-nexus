import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { ApiClientService } from '../../../core/services/api-client.service';
import { ProjectDto, ProjectMemberDto } from '../../../shared/models/auth.model';

@Component({
  selector: 'app-project-list',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './project-list.component.html',
  styleUrl: './project-list.component.css'
})
export class ProjectListComponent implements OnInit {
  readonly authState = inject(AuthStateService);
  private readonly api = inject(ApiClientService);
  readonly projects: ProjectDto[] = [];
  membersByProject: Record<number, ProjectMemberDto[]> = {};
  projectName = '';
  projectDescription = '';
  memberUserId = '';
  openProjectId: number | null = null;
  isLoading = false;
  errorMessage = '';
  successMessage = '';

  get userRoles(): string[] {
    return this.authState.getRoles();
  }

  canCreateProject(): boolean {
    return this.userRoles.includes('ADMIN') || this.userRoles.includes('PROJECT_MANAGER');
  }

  ngOnInit(): void {
    this.loadProjects();
  }

  canManage(project: ProjectDto): boolean {
    return this.userRoles.includes('ADMIN')
      || (this.userRoles.includes('PROJECT_MANAGER')
        && project.ownerId === this.authState.getSession()?.userId);
  }

  loadProjects(): void {
    this.isLoading = true;
    this.api.get<ProjectDto[]>('/projects').subscribe({
      next: (response) => {
        this.projects.splice(0, this.projects.length, ...(response.data ?? []));
        this.isLoading = false;
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to load projects.';
        this.isLoading = false;
      }
    });
  }

  createProject(): void {
    this.errorMessage = '';
    this.api.post<ProjectDto>('/projects', {
      name: this.projectName.trim(),
      description: this.projectDescription.trim()
    }).subscribe({
      next: (response) => {
        if (response.data) {
          this.projects.push(response.data);
          this.projectName = '';
          this.projectDescription = '';
          this.successMessage = 'Project created.';
        }
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to create project.';
      }
    });
  }

  toggleMembers(projectId: number): void {
    if (this.openProjectId === projectId) {
      this.openProjectId = null;
      return;
    }
    this.openProjectId = projectId;
    this.loadMembers(projectId);
  }

  loadMembers(projectId: number): void {
    this.api.get<ProjectMemberDto[]>(`/projects/${projectId}/members`).subscribe({
      next: (response) => {
        this.membersByProject[projectId] = response.data ?? [];
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to load project members.';
      }
    });
  }

  assignMember(projectId: number): void {
    this.api.post<ProjectMemberDto>(`/projects/${projectId}/members`, {
      userId: this.memberUserId.trim()
    }).subscribe({
      next: () => {
        this.memberUserId = '';
        this.successMessage = 'Project membership assigned.';
        this.loadMembers(projectId);
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to assign project member.';
      }
    });
  }

  endMembership(projectId: number, userId: string): void {
    this.api.delete<void>(`/projects/${projectId}/members/${encodeURIComponent(userId)}`).subscribe({
      next: () => {
        this.successMessage = 'Project membership ended.';
        this.loadMembers(projectId);
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to end project membership.';
      }
    });
  }

  toggleProjectStatus(project: ProjectDto): void {
    const status = project.status === 'ACTIVE' ? 'ARCHIVED' : 'ACTIVE';
    this.api.patch<ProjectDto>(`/projects/${project.id}`, { status }).subscribe({
      next: (response) => {
        if (response.data) {
          const index = this.projects.findIndex((entry) => entry.id === project.id);
          if (index >= 0) this.projects[index] = response.data;
          this.successMessage = `Project ${status.toLowerCase()}.`;
        }
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to update project.';
      }
    });
  }
}