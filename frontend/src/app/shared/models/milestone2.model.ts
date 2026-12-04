export type SprintStatus = 'ACTIVE' | 'COMPLETED';
export type TaskStatus = 'TODO' | 'IN_PROGRESS' | 'DONE';
export type TaskPriority = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';

export interface SprintDto {
  id: number;
  projectId: number;
  projectName: string;
  name: string;
  goal: string;
  startDate: string;
  endDate: string;
  status: SprintStatus;
  createdByUserId: string;
  createdByName: string;
  completedAt: string | null;
  createdAt: string;
  updatedAt: string;
  totalTasks: number;
  completedTasks: number;
  totalStoryPoints: number;
  completedStoryPoints: number;
  completionPercentage: number;
}

export interface CreateSprintRequest {
  name: string;
  goal: string;
  startDate: string;
  endDate: string;
}

export interface UpdateSprintRequest {
  name?: string;
  goal?: string;
  startDate?: string;
  endDate?: string;
  status?: SprintStatus;
}

export interface TaskDto {
  id: number;
  projectId: number;
  projectName: string;
  sprintId: number;
  sprintName: string;
  title: string;
  description: string | null;
  assigneeUserId: string | null;
  assigneeName: string | null;
  createdByUserId: string;
  createdByName: string;
  priority: TaskPriority;
  status: TaskStatus;
  storyPoints: number;
  completedAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface CreateTaskRequest {
  title: string;
  description?: string;
  assigneeUserId?: string;
  priority: TaskPriority;
  storyPoints: number;
}

export interface UpdateTaskRequest {
  title?: string;
  description?: string;
  assigneeUserId?: string;
  clearAssignee?: boolean;
  priority?: TaskPriority;
  status?: TaskStatus;
  storyPoints?: number;
}

export interface KanbanBoardDto {
  sprintId: number;
  sprintName: string;
  projectId: number;
  projectName: string;
  sprintStatus: SprintStatus;
  todo: TaskDto[];
  inProgress: TaskDto[];
  done: TaskDto[];
}

export interface BurndownPointDto {
  date: string;
  idealRemainingPoints: number;
  actualRemainingPoints: number;
}

export interface SprintDashboardDto {
  sprintId: number;
  sprintName: string;
  sprintGoal: string;
  projectId: number;
  projectName: string;
  status: SprintStatus;
  startDate: string;
  endDate: string;
  totalTasks: number;
  todoTasks: number;
  inProgressTasks: number;
  completedTasks: number;
  pendingTasks: number;
  totalStoryPoints: number;
  completedStoryPoints: number;
  remainingStoryPoints: number;
  velocity: number;
  completionPercentage: number;
  storyPointCompletionPercentage: number;
  completedSprintsCount: number;
  burndown: BurndownPointDto[];
  burndownNote: string;
}
