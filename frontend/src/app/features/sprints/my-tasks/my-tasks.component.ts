import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Milestone2ApiService } from '../../../core/services/milestone2-api.service';
import { TaskDto, TaskStatus } from '../../../shared/models/milestone2.model';

@Component({
  selector: 'app-my-tasks',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './my-tasks.component.html',
  styleUrl: './my-tasks.component.css'
})
export class MyTasksComponent implements OnInit {
  private readonly m2Api = inject(Milestone2ApiService);

  tasks: TaskDto[] = [];
  statusFilter: '' | TaskStatus = '';
  isLoading = false;
  errorMessage = '';
  successMessage = '';

  readonly statuses: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'DONE'];

  get filteredTasks(): TaskDto[] {
    if (!this.statusFilter) return this.tasks;
    return this.tasks.filter(t => t.status === this.statusFilter);
  }

  ngOnInit(): void {
    this.loadTasks();
  }

  loadTasks(): void {
    this.isLoading = true;
    this.errorMessage = '';
    this.m2Api.getMyTasks().subscribe({
      next: (res) => {
        this.tasks = res.data ?? [];
        this.isLoading = false;
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to load assigned tasks.';
        this.isLoading = false;
      }
    });
  }

  updateStatus(task: TaskDto, nextStatus: TaskStatus): void {
    this.errorMessage = '';
    this.successMessage = '';
    this.m2Api.updateTaskStatus(task.id, nextStatus).subscribe({
      next: (res) => {
        if (res.data) {
          this.tasks = this.tasks.map(t => t.id === task.id ? res.data! : t);
          this.successMessage = `Updated "${task.title}" to ${this.formatStatus(nextStatus)}.`;
        }
      },
      error: (err: { error?: { message?: string } }) => {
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
