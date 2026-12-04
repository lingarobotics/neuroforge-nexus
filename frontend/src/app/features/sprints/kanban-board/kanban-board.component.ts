import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { Milestone2ApiService } from '../../../core/services/milestone2-api.service';
import { KanbanBoardDto, TaskDto, TaskStatus } from '../../../shared/models/milestone2.model';

@Component({
  selector: 'app-kanban-board',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './kanban-board.component.html',
  styleUrl: './kanban-board.component.css'
})
export class KanbanBoardComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  readonly authState = inject(AuthStateService);
  private readonly m2Api = inject(Milestone2ApiService);

  sprintId = 0;
  board: KanbanBoardDto | null = null;
  draggedTask: TaskDto | null = null;
  dragOverColumn: TaskStatus | null = null;

  isLoading = false;
  updatingTaskId: number | null = null;
  errorMessage = '';
  successMessage = '';

  readonly columns: { status: TaskStatus; label: string }[] = [
    { status: 'TODO', label: 'To Do' },
    { status: 'IN_PROGRESS', label: 'In Progress' },
    { status: 'DONE', label: 'Done' }
  ];

  get currentUserId(): string | undefined {
    return this.authState.getSession()?.userId;
  }

  get canManageSprint(): boolean {
    const roles = this.authState.getRoles();
    return roles.includes('ADMIN') || roles.includes('PROJECT_MANAGER');
  }

  ngOnInit(): void {
    this.sprintId = Number(this.route.snapshot.paramMap.get('sprintId'));
    if (this.sprintId > 0) {
      this.loadBoard();
    } else {
      this.errorMessage = 'Invalid sprint ID.';
    }
  }

  loadBoard(): void {
    this.isLoading = true;
    this.errorMessage = '';
    this.m2Api.getKanbanBoard(this.sprintId).subscribe({
      next: (res) => {
        this.board = res.data;
        this.isLoading = false;
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to load Kanban board.';
        this.isLoading = false;
      }
    });
  }

  tasksForColumn(status: TaskStatus): TaskDto[] {
    if (!this.board) return [];
    switch (status) {
      case 'TODO': return this.board.todo;
      case 'IN_PROGRESS': return this.board.inProgress;
      case 'DONE': return this.board.done;
    }
  }

  canMoveTask(task: TaskDto): boolean {
    if (!this.board || this.board.sprintStatus === 'COMPLETED') return false;
    return this.canManageSprint
      || (task.assigneeUserId !== null && task.assigneeUserId === this.currentUserId);
  }

  onDragStart(task: TaskDto, event: DragEvent): void {
    if (!this.canMoveTask(task)) {
      event.preventDefault();
      return;
    }
    this.draggedTask = task;
    event.dataTransfer?.setData('text/plain', String(task.id));
  }

  onDragOver(status: TaskStatus, event: DragEvent): void {
    if (!this.draggedTask) return;
    event.preventDefault();
    this.dragOverColumn = status;
  }

  onDragLeave(): void {
    this.dragOverColumn = null;
  }

  onDrop(targetStatus: TaskStatus, event: DragEvent): void {
    event.preventDefault();
    this.dragOverColumn = null;
    if (!this.draggedTask) return;
    const task = this.draggedTask;
    this.draggedTask = null;
    if (task.status !== targetStatus) {
      this.moveTask(task, targetStatus);
    }
  }

  moveTask(task: TaskDto, targetStatus: TaskStatus): void {
    if (!this.canMoveTask(task) || task.status === targetStatus) return;
    this.errorMessage = '';
    this.successMessage = '';
    this.updatingTaskId = task.id;

    this.m2Api.updateTaskStatus(task.id, targetStatus).subscribe({
      next: () => {
        this.updatingTaskId = null;
        this.successMessage = `Moved "${task.title}" to ${this.formatStatus(targetStatus)}.`;
        this.loadBoard();
      },
      error: (err: { error?: { message?: string } }) => {
        this.updatingTaskId = null;
        this.errorMessage = err.error?.message ?? 'Unable to update task status.';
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
}
