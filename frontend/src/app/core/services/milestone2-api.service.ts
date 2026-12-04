import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { ApiClientService } from './api-client.service';
import { ApiResponse } from '../../shared/models/api.model';
import { ProjectDto, ProjectMemberDto } from '../../shared/models/auth.model';
import {
  CreateSprintRequest,
  CreateTaskRequest,
  KanbanBoardDto,
  SprintDashboardDto,
  SprintDto,
  SprintStatus,
  TaskDto,
  TaskPriority,
  TaskStatus,
  UpdateSprintRequest,
  UpdateTaskRequest
} from '../../shared/models/milestone2.model';

@Injectable({
  providedIn: 'root'
})
export class Milestone2ApiService {
  private readonly api = inject(ApiClientService);

  getProjects(): Observable<ApiResponse<ProjectDto[]>> {
    return this.api.get<ProjectDto[]>('/projects');
  }

  getProjectMembers(projectId: number): Observable<ApiResponse<ProjectMemberDto[]>> {
    return this.api.get<ProjectMemberDto[]>(`/projects/${projectId}/members`);
  }

  getActiveSprints(): Observable<ApiResponse<SprintDto[]>> {
    return this.api.get<SprintDto[]>('/sprints/active');
  }

  getCompletedSprints(): Observable<ApiResponse<SprintDto[]>> {
    return this.api.get<SprintDto[]>('/sprints/completed');
  }

  getProjectSprints(projectId: number, status?: SprintStatus): Observable<ApiResponse<SprintDto[]>> {
    const query = status ? `?status=${status}` : '';
    return this.api.get<SprintDto[]>(`/projects/${projectId}/sprints${query}`);
  }

  getSprint(sprintId: number): Observable<ApiResponse<SprintDto>> {
    return this.api.get<SprintDto>(`/sprints/${sprintId}`);
  }

  createSprint(projectId: number, request: CreateSprintRequest): Observable<ApiResponse<SprintDto>> {
    return this.api.post<SprintDto>(`/projects/${projectId}/sprints`, request);
  }

  updateSprint(sprintId: number, request: UpdateSprintRequest): Observable<ApiResponse<SprintDto>> {
    return this.api.patch<SprintDto>(`/sprints/${sprintId}`, request);
  }

  getSprintTasks(
    sprintId: number,
    filters?: { status?: TaskStatus; priority?: TaskPriority; assigneeUserId?: string }
  ): Observable<ApiResponse<TaskDto[]>> {
    const params = new URLSearchParams();
    if (filters?.status) params.set('status', filters.status);
    if (filters?.priority) params.set('priority', filters.priority);
    if (filters?.assigneeUserId) params.set('assigneeUserId', filters.assigneeUserId);
    const qs = params.toString();
    return this.api.get<TaskDto[]>(`/sprints/${sprintId}/tasks${qs ? `?${qs}` : ''}`);
  }

  getMyTasks(): Observable<ApiResponse<TaskDto[]>> {
    return this.api.get<TaskDto[]>('/tasks/my');
  }

  createTask(sprintId: number, request: CreateTaskRequest): Observable<ApiResponse<TaskDto>> {
    return this.api.post<TaskDto>(`/sprints/${sprintId}/tasks`, request);
  }

  updateTask(taskId: number, request: UpdateTaskRequest): Observable<ApiResponse<TaskDto>> {
    return this.api.patch<TaskDto>(`/tasks/${taskId}`, request);
  }

  assignTask(taskId: number, assigneeUserId: string | null): Observable<ApiResponse<TaskDto>> {
    return this.api.patch<TaskDto>(`/tasks/${taskId}/assign`, { assigneeUserId });
  }

  updateTaskStatus(taskId: number, status: TaskStatus): Observable<ApiResponse<TaskDto>> {
    return this.api.patch<TaskDto>(`/tasks/${taskId}/status`, { status });
  }

  getKanbanBoard(sprintId: number): Observable<ApiResponse<KanbanBoardDto>> {
    return this.api.get<KanbanBoardDto>(`/sprints/${sprintId}/kanban`);
  }

  getSprintDashboard(sprintId: number): Observable<ApiResponse<SprintDashboardDto>> {
    return this.api.get<SprintDashboardDto>(`/sprints/${sprintId}/dashboard`);
  }
}
