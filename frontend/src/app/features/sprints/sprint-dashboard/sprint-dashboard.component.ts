import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Milestone2ApiService } from '../../../core/services/milestone2-api.service';
import { SprintDashboardDto } from '../../../shared/models/milestone2.model';

@Component({
  selector: 'app-sprint-dashboard',
  standalone: true,
  imports: [CommonModule, RouterLink],
  templateUrl: './sprint-dashboard.component.html',
  styleUrl: './sprint-dashboard.component.css'
})
export class SprintDashboardComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly m2Api = inject(Milestone2ApiService);

  sprintId = 0;
  dashboard: SprintDashboardDto | null = null;
  isLoading = false;
  errorMessage = '';

  ngOnInit(): void {
    this.sprintId = Number(this.route.snapshot.paramMap.get('sprintId'));
    if (this.sprintId > 0) {
      this.loadDashboard();
    } else {
      this.errorMessage = 'Invalid sprint ID.';
    }
  }

  loadDashboard(): void {
    this.isLoading = true;
    this.errorMessage = '';
    this.m2Api.getSprintDashboard(this.sprintId).subscribe({
      next: (res) => {
        this.dashboard = res.data;
        this.isLoading = false;
      },
      error: (err: { error?: { message?: string } }) => {
        this.errorMessage = err.error?.message ?? 'Unable to load sprint dashboard.';
        this.isLoading = false;
      }
    });
  }

  get idealPolyline(): string {
    if (!this.dashboard || this.dashboard.burndown.length === 0) return '';
    return this.buildPolyline(this.dashboard.burndown.map(p => p.idealRemainingPoints));
  }

  get actualPolyline(): string {
    if (!this.dashboard || this.dashboard.burndown.length === 0) return '';
    return this.buildPolyline(this.dashboard.burndown.map(p => p.actualRemainingPoints));
  }

  private buildPolyline(values: number[]): string {
    const count = values.length;
    if (count === 0) return '';
    const maxVal = Math.max(
      this.dashboard?.totalStoryPoints ?? 0,
      ...values,
      1
    );
    const width = 560;
    const height = 180;
    const padX = 20;
    const padY = 15;
    const usableW = width - padX * 2;
    const usableH = height - padY * 2;

    return values.map((val, idx) => {
      const x = count === 1 ? padX + usableW / 2 : padX + (idx / (count - 1)) * usableW;
      const y = padY + usableH - (val / maxVal) * usableH;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    }).join(' ');
  }
}
