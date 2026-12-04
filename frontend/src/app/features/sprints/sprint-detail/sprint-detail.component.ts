import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { Milestone2ApiService } from '../../../core/services/milestone2-api.service';
import { ProjectMemberDto } from '../../../shared/models/auth.model';
import {
  SprintDto,
  TaskDto,
  TaskPriority,
  TaskStatus
} from '../../../shared/models/milestone2.model';

@Component({
  selector: 'app-sprint-detail',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './sprint-detail.component.html',
  styleUrl: './sprint-detail.component.css'
})
export class SprintDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  readonly authState = inject(AuthStateService);
  private readonly m2Api = inject(Milestone2ApiService);

  sprintId = 0;
  sprint: SprintDto | null = null;
  tasks: TaskDto[] = [];
  members: ProjectMemberDto[] = [];

  // Filters
  statusFilter: '' | TaskStatus = '';
  priorityFilter: '' | TaskPriority = '';

  // Create Task form
  taskTitle = '';
  taskDescription = '';
  taskPriority: TaskPriority = 'MEDIUM';
  taskStoryPoints = 3;
  taskAssigneeUserId = '';

  // Edit Task inline
  editingTaskId: number | null = null;
  editTitle = '';
  editDescription = '';
  editPriority: TaskPriority = 'MEDIUM';
  editStoryPoints = 3;
  editAssigneeUserId = '';

  isLoading = false;
  isSubmitting = false;
  errorMessage = '';
  successMessage = '';

  readonly priorities: TaskPriority[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];
  readonly statuses: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'DONE'];

  get userRoles(): string[] {
    return this.authState.getRoles();
  }

  get currentUserId(): string | undefined {
    return this.authState.getSession()?.userId;
  }

  get canManageSprint(): boolean {
    return this.userRoles.includes('ADMIN') || this.userRoles.includes('PROJECT_MANAGER');
  }

  get filteredTasks(): TaskDto[] {
    return this.tasks.filter(t => {
      if (this.statusFilter && t.status !== this.statusFilter) return false;
      if (this.priorityFilter && t.priority !== this.priorityFilter) return false;
      return true;
    });
  }

  get eligibleMembers(): ProjectMemberDto[] {
    return this.members.filter(m => m.assignmentStatus === 'ACTIVE');
  }

  ngOnInit(): void {
    this.sprintId = Number(this.route.snapshot.paramMap.get('sprintId'));
    if (this.sprintId > 0) {
      this.loadAll();
    } else {
      this.errorMessage = 'Invalid sprint ID.';
    }
  }

  loadAll(): void {
    this.isLoading = true;
    this.errorMessage = '';

    this.m2Api.getSprint(this.sprintId).subscribe({
      next: (res) => {
        this.sprint = res.data;
        if (this.sprint) {
          this.loadMembers(this.sprint.projectId);
        }
        this.loadTasks();
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to load sprint details.';
        this.isLoading = false;
      }
    });
  }

  loadMembers(projectId: number): void {
    this.m2Api.getProjectMembers(projectId).subscribe({
      next: (res) => {
        this.members = res.data ?? [];
      },
      error: () => {
        // Non-fatal
      }
    });
  }

  loadTasks(): void {
    this.m2Api.getSprintTasks(this.sprintId).subscribe({
      next: (res) => {
        this.tasks = res.data ?? [];
        this.isLoading = false;
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to load sprint tasks.';
        this.isLoading = false;
      }
    });
  }

  createTask(): void {
    this.errorMessage = '';
    this.successMessage = '';
    if (!this.taskTitle.trim()) {
      this.errorMessage = 'Task title is required.';
      return;
    }
    if (!this.taskStoryPoints || this.taskStoryPoints < 1 || this.taskStoryPoints > 100) {
      this.errorMessage = 'Story points must be between 1 and 100.';
      return;
    }

    this.isSubmitting = true;
    this.m2Api.createTask(this.sprintId, {
      title: this.taskTitle.trim(),
      description: this.taskDescription.trim() || undefined,
      assigneeUserId: this.taskAssigneeUserId || undefined,
      priority: this.taskPriority,
      storyPoints: Number(this.taskStoryPoints)
    }).subscribe({
      next: (res) => {
        if (res.data) {
          this.tasks = [...this.tasks, res.data];
          this.taskTitle = '';
          this.taskDescription = '';
          this.taskPriority = 'MEDIUM';
          this.taskStoryPoints = 3;
          this.taskAssigneeUserId = '';
          this.successMessage = 'Task created.';
          this.refreshSprintSummary();
        }
        this.isSubmitting = false;
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to create task.';
        this.isSubmitting = false;
      }
    });
  }

  canUpdateTaskStatus(task: TaskDto): boolean {
    if (this.sprint?.status === 'COMPLETED') return false;
    return this.canManageSprint || (task.assigneeUserId !== null && task.assigneeUserId === this.currentUserId);
  }

  changeStatus(task: TaskDto, status: TaskStatus): void {
    this.errorMessage = '';
    this.successMessage = '';
    this.m2Api.updateTaskStatus(task.id, status).subscribe({
      next: (res) => {
        if (res.data) {
          this.tasks = this.tasks.map(t => t.id === task.id ? res.data! : t);
          this.successMessage = `Task "${task.title}" moved to ${this.formatStatus(status)}.`;
          this.refreshSprintSummary();
        }
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to update task status.';
      }
    });
  }

  startEdit(task: TaskDto): void {
    this.editingTaskId = task.id;
    this.editTitle = task.title;
    this.editDescription = task.description ?? '';
    this.editPriority = task.priority;
    this.editStoryPoints = task.storyPoints;
    this.editAssigneeUserId = task.assigneeUserId ?? '';
  }

  cancelEdit(): void {
    this.editingTaskId = null;
  }

  saveEdit(task: TaskDto): void {
    this.errorMessage = '';
    this.successMessage = '';
    this.m2Api.updateTask(task.id, {
      title: this.editTitle.trim(),
      description: this.editDescription.trim(),
      priority: this.editPriority,
      storyPoints: Number(this.editStoryPoints),
      assigneeUserId: this.editAssigneeUserId || undefined,
      clearAssignee: !this.editAssigneeUserId
    }).subscribe({
      next: (res) => {
        if (res.data) {
          this.tasks = this.tasks.map(t => t.id === task.id ? res.data! : t);
          this.editingTaskId = null;
          this.successMessage = 'Task updated.';
          this.refreshSprintSummary();
        }
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to update task.';
      }
    });
  }

  toggleSprintCompletion(): void {
    if (!this.sprint) return;
    const nextStatus = this.sprint.status === 'ACTIVE' ? 'COMPLETED' : 'ACTIVE';
    this.errorMessage = '';
    this.successMessage = '';
    this.m2Api.updateSprint(this.sprint.id, { status: nextStatus }).subscribe({
      next: (res) => {
        if (res.data) {
          this.sprint = res.data;
          this.successMessage = nextStatus === 'COMPLETED'
            ? 'Sprint marked as COMPLETED.'
            : 'Sprint reopened as ACTIVE.';
        }
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to update sprint status.';
      }
    });
  }

  formatStatus(status: TaskStatus): string {
    switch (status) {
      case 'TODO': return 'To Do';
      case 'IN_PROGRESS': return 'In Progress';
      case 'DONE': return 'Done';
    }
  }

  private refreshSprintSummary(): void {
    this.m2Api.getSprint(this.sprintId).subscribe({
      next: (res) => {
        if (res.data) this.sprint = res.data;
      }
    });
  }
}
