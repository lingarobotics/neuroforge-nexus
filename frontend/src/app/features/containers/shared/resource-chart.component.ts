import { Component, Input } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { ContainerMetricPoint } from '../../../shared/models/docker-engine.model';

/**
 * Lightweight native-SVG resource chart (matching sprint-dashboard precedent).
 * Breaks polylines across null/missing values so disconnections appear as explicit gaps.
 */
@Component({
  selector: 'app-resource-chart',
  standalone: true,
  imports: [DatePipe, DecimalPipe],
  template: `
    <div class="chart-wrap">
      <h4>{{ label }}</h4>
      @if (points.length === 0) {
        <p>No metric samples recorded in this window.</p>
      } @else {
        <svg viewBox="0 0 400 110" role="img" [attr.aria-label]="label + ' time series'" style="width:100%;max-width:460px;height:110px;border:1px solid #cbd5e1;border-radius:6px;background:#f8fafc;">
          @for (segment of segments; track $index) {
            <polyline fill="none" stroke="#0f766e" stroke-width="2" [attr.points]="segment" />
          }
        </svg>
        <details>
          <summary>Metric samples ({{ points.length }})</summary>
          <table>
            <thead><tr><th>Time</th><th>Value</th><th>Quality</th></tr></thead>
            <tbody>
              @for (p of points; track p.sampledAt) {
                <tr>
                  <td>{{ p.sampledAt | date:'shortTime' }}</td>
                  <td>{{ valueOf(p) !== null ? (valueOf(p) | number:'1.1-2') : 'Unavailable' }}</td>
                  <td>{{ p.sampleQuality }}</td>
                </tr>
              }
            </tbody>
          </table>
        </details>
      }
    </div>
  `
})
export class ResourceChartComponent {
  @Input() label = 'Metric';
  @Input() metric: 'cpuPercent' | 'memoryPercent' = 'cpuPercent';
  @Input() points: ContainerMetricPoint[] = [];

  valueOf(p: ContainerMetricPoint): number | null {
    return this.metric === 'cpuPercent' ? p.cpuPercent : p.memoryPercent;
  }

  get segments(): string[] {
    if (this.points.length === 0) return [];
    const vals = this.points.map(p => this.valueOf(p));
    const max = Math.max(100, ...vals.filter((v): v is number => v !== null));
    const n = Math.max(1, this.points.length - 1);
    const segs: string[] = [];
    let current: string[] = [];
    vals.forEach((v, i) => {
      if (v === null) {
        if (current.length > 1) segs.push(current.join(' '));
        current = [];
        return;
      }
      const x = Math.round((i / n) * 380 + 10);
      const y = Math.round(95 - (Math.min(v, max) / max) * 80);
      current.push(`${x},${y}`);
    });
    if (current.length > 1) segs.push(current.join(' '));
    return segs;
  }
}
