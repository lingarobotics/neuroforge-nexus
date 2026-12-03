import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { ApiClientService } from '../../../core/services/api-client.service';
import {
  EmployeeSummaryDto,
  ProjectDto,
  ProjectMemberDto,
  UpdateProjectRequest
} from '../../../shared/models/auth.model';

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
  readonly directory: EmployeeSummaryDto[] = [];
  membersByProject: Record<number, ProjectMemberDto[]> = {};
  memberUserIdByProject: Record<number, string> = {};

  projectName = '';
  projectDescription = '';
  projectOwnerUserId = '';

  editingProjectId: number | null = null;
  editProjectName = '';
  editProjectDescription = '';
  editProjectOwnerUserId = '';

  openProjectId: number | null = null;
  isLoading = false;
  errorMessage = '';
  successMessage = '';

  get userRoles(): string[] {
    return this.authState.getRoles();
  }

  get isAdmin(): boolean {
    return this.userRoles.includes('ADMIN');
  }

  get ownerCandidates(): EmployeeSummaryDto[] {
    return this.directory.filter(
      (employee) => employee.role === 'ADMIN' || employee.role === 'PROJECT_MANAGER'
    );
  }

  get activeMemberCandidates(): EmployeeSummaryDto[] {
    return this.directory.filter((employee) => employee.employmentStatus === 'ACTIVE');
  }

  canCreateProject(): boolean {
    return this.isAdmin || this.userRoles.includes('PROJECT_MANAGER');
  }

  ngOnInit(): void {
    this.loadProjects();
    if (this.canCreateProject()) {
      this.loadDirectory();
    }
  }

  canManage(project: ProjectDto): boolean {
    return this.isAdmin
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

  loadDirectory(): void {
    this.api.get<EmployeeSummaryDto[]>('/employees/directory').subscribe({
      next: (response) => {
        this.directory.splice(0, this.directory.length, ...(response.data ?? []));
      },
      error: () => {
        // Non-fatal fallback: manual ID entry remains available if directory cannot load
      }
    });
  }

  createProject(): void {
    this.errorMessage = '';
    this.successMessage = '';
    this.api.post<ProjectDto>('/projects', {
      name: this.projectName.trim(),
      description: this.projectDescription.trim(),
      ownerUserId: this.isAdmin && this.projectOwnerUserId ? this.projectOwnerUserId : undefined
    }).subscribe({
      next: (response) => {
        if (response.data) {
          this.projects.push(response.data);
          this.projectName = '';
          this.projectDescription = '';
          this.projectOwnerUserId = '';
          this.successMessage = 'Project created.';
        }
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to create project.';
      }
    });
  }

  startEdit(project: ProjectDto): void {
    this.errorMessage = '';
    this.successMessage = '';
    this.editingProjectId = project.id;
    this.editProjectName = project.name;
    this.editProjectDescription = project.description ?? '';
    this.editProjectOwnerUserId = project.ownerId;
  }

  cancelEdit(): void {
    this.editingProjectId = null;
  }

  saveEdit(project: ProjectDto): void {
    this.errorMessage = '';
    this.successMessage = '';
    const payload: UpdateProjectRequest = {
      name: this.editProjectName.trim(),
      description: this.editProjectDescription
    };
    if (this.isAdmin && this.editProjectOwnerUserId) {
      payload.ownerUserId = this.editProjectOwnerUserId;
    }
    this.api.patch<ProjectDto>(`/projects/${project.id}`, payload).subscribe({
      next: (response) => {
        if (response.data) {
          const index = this.projects.findIndex((entry) => entry.id === project.id);
          if (index >= 0) this.projects[index] = response.data;
          this.successMessage = 'Project updated.';
        }
        this.editingProjectId = null;
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to update project.';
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
    const selectedId = (this.memberUserIdByProject[projectId] ?? '').trim();
    if (!selectedId) {
      this.errorMessage = 'Please select or enter an employee user ID.';
      return;
    }
    this.errorMessage = '';
    this.successMessage = '';
    this.api.post<ProjectMemberDto>(`/projects/${projectId}/members`, {
      userId: selectedId
    }).subscribe({
      next: () => {
        this.memberUserIdByProject[projectId] = '';
        this.successMessage = 'Project membership assigned.';
        this.loadMembers(projectId);
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to assign project member.';
      }
    });
  }

  endMembership(projectId: number, userId: string): void {
    this.errorMessage = '';
    this.successMessage = '';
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
    this.errorMessage = '';
    this.successMessage = '';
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
