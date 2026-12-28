import { CommonModule } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Component, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';

type ContainerTab = 'overview' | 'connections' | 'containers' | 'images';

@Component({
  selector: 'app-container-management',
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div class="page-shell">
      <header class="page-header">
        <div>
          <h1>Container Management</h1>
          <p class="subtitle">Manage Docker Engine connections, live containers, logs, and local engine images.</p>
        </div>
      </header>

      @if (errorMessage) {
        <div class="alert alert-error">{{ errorMessage }}</div>
      }
      @if (statusMessage) {
        <div class="alert alert-success">{{ statusMessage }}</div>
      }

      <nav class="tab-bar">
        <button type="button" class="tab-btn" [class.active]="activeTab === 'overview'" (click)="activeTab = 'overview'">Overview</button>
        <button type="button" class="tab-btn" [class.active]="activeTab === 'connections'" (click)="activeTab = 'connections'">Docker Connections</button>
        <button type="button" class="tab-btn" [class.active]="activeTab === 'containers'" (click)="activeTab = 'containers'">Containers</button>
        <button type="button" class="tab-btn" [class.active]="activeTab === 'images'" (click)="activeTab = 'images'">Images</button>
      </nav>

      @if (activeTab === 'overview') {
        <section class="card-grid">
          <div class="card"><h3>Docker Engines</h3><p class="metric">{{ engines.length }}</p></div>
          <div class="card"><h3>Containers</h3><p class="metric">{{ containers.length }}</p></div>
          <div class="card"><h3>Local Images</h3><p class="metric">{{ images.length }}</p></div>
        </section>
      }

      @if (activeTab === 'connections') {
        <section class="card">
          <h3>Add Docker Engine Connection</h3>
          <div class="form-grid">
            <input [(ngModel)]="engineForm.name" placeholder="Engine Name" />
            <input [(ngModel)]="engineForm.endpointUrl" placeholder="Endpoint URL (e.g. https://docker-host:2376)" />
            <select [(ngModel)]="engineForm.connectionType">
              <option value="REMOTE_TLS">REMOTE_TLS</option>
              <option value="ISOLATED_RUNNER">ISOLATED_RUNNER</option>
              <option value="LOCAL_TCP">LOCAL_TCP</option>
            </select>
            <label><input type="checkbox" [(ngModel)]="engineForm.tlsEnabled" /> TLS Enabled</label>
            <label><input type="checkbox" [(ngModel)]="engineForm.privateHost" /> Private / Internal Host</label>
          </div>
          <div class="actions">
            <button type="button" class="btn btn-secondary" (click)="testEngine()">Test Connection</button>
            <button type="button" class="btn btn-primary" (click)="saveEngine()">Save Engine</button>
          </div>
        </section>

        <section class="card">
          <h3>Configured Docker Engines</h3>
          <table class="data-table">
            <thead>
              <tr><th>Name</th><th>Endpoint</th><th>Status</th><th>Health</th><th>Version</th><th>Actions</th></tr>
            </thead>
            <tbody>
              @for (e of engines; track e.id) {
                <tr>
                  <td>{{ e.name }}</td>
                  <td>{{ e.endpointUrl }}</td>
                  <td>{{ e.status }}</td>
                  <td>{{ e.lastHealthStatus }}</td>
                  <td>{{ e.engineVersion || '-' }}</td>
                  <td>
                    <button type="button" class="btn btn-sm" (click)="selectEngine(e.id)">Select</button>
                    <button type="button" class="btn btn-sm" (click)="checkHealth(e.id)">Health</button>
                    <button type="button" class="btn btn-sm btn-danger" (click)="revokeEngine(e.id)">Revoke</button>
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </section>
      }

      @if (activeTab === 'containers') {
        <section class="card">
          <h3>Containers (Engine #{{ selectedEngineId || '-' }})</h3>
          <button type="button" class="btn btn-secondary" (click)="loadContainers()">Refresh Containers</button>
          <table class="data-table">
            <thead><tr><th>ID</th><th>Image</th><th>State</th><th>Status</th><th>Actions</th></tr></thead>
            <tbody>
              @for (c of containers; track c.Id) {
                <tr>
                  <td>{{ (c.Id || '').slice(0, 12) }}</td>
                  <td>{{ c.Image }}</td>
                  <td>{{ c.State }}</td>
                  <td>{{ c.Status }}</td>
                  <td>
                    <button type="button" class="btn btn-sm" (click)="startContainer(c.Id)">Start</button>
                    <button type="button" class="btn btn-sm" (click)="stopContainer(c.Id)">Stop</button>
                    <button type="button" class="btn btn-sm" (click)="loadLogs(c.Id)">Logs</button>
                  </td>
                </tr>
              }
            </tbody>
          </table>
          @if (containerLogs !== null) {
            <pre class="code-block">{{ containerLogs }}</pre>
          }
        </section>
      }

      @if (activeTab === 'images') {
        <section class="card">
          <h3>Local Engine Images (Engine #{{ selectedEngineId || '-' }})</h3>
          <button type="button" class="btn btn-secondary" (click)="loadImages()">Refresh Images</button>
          <table class="data-table">
            <thead><tr><th>ID</th><th>RepoTags</th><th>Size</th></tr></thead>
            <tbody>
              @for (img of images; track img.Id) {
                <tr>
                  <td>{{ (img.Id || '').slice(0, 19) }}</td>
                  <td>{{ (img.RepoTags || []).join(', ') }}</td>
                  <td>{{ img.Size }}</td>
                </tr>
              }
            </tbody>
          </table>
        </section>
      }
    </div>
  `,
  styles: [`
    .page-shell { padding: 1.5rem; display: flex; flex-direction: column; gap: 1rem; }
    .tab-bar { display: flex; gap: 0.5rem; flex-wrap: wrap; }
    .tab-btn { padding: 0.5rem 1rem; border: 1px solid #d0d7de; background: #fff; border-radius: 6px; cursor: pointer; }
    .tab-btn.active { background: #0f172a; color: #fff; border-color: #0f172a; }
    .card-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 1rem; }
    .card { background: #fff; border: 1px solid #e2e8f0; border-radius: 8px; padding: 1rem; }
    .form-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 0.75rem; margin-bottom: 1rem; }
    .actions { display: flex; gap: 0.5rem; align-items: center; }
    .data-table { width: 100%; border-collapse: collapse; margin-top: 0.75rem; }
    .data-table th, .data-table td { padding: 0.5rem; border-bottom: 1px solid #e2e8f0; text-align: left; }
    .alert { padding: 0.75rem 1rem; border-radius: 6px; }
    .alert-error { background: #fef2f2; color: #991b1b; }
    .alert-success { background: #f0fdf4; color: #166534; }
    .code-block { background: #0f172a; color: #e2e8f0; padding: 1rem; border-radius: 6px; overflow: auto; max-height: 320px; }
  `]
})
export class ContainerManagementComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly api = '';

  activeTab: ContainerTab = 'overview';
  engines: any[] = [];
  containers: any[] = [];
  images: any[] = [];
  selectedEngineId: number | null = null;
  containerLogs: string | null = null;
  statusMessage: string | null = null;
  errorMessage: string | null = null;

  engineForm = {
    name: '',
    endpointUrl: '',
    connectionType: 'REMOTE_TLS',
    tlsEnabled: true,
    privateHost: false
  };

  ngOnInit(): void {
    this.loadEngines();
  }

  loadEngines(): void {
    this.http.get<any>(`${this.api}/api/v1/containers/engines`).subscribe({
      next: (res) => {
        this.engines = res.data ?? [];
        if (!this.selectedEngineId && this.engines.length > 0) {
          this.selectedEngineId = this.engines[0].id;
        }
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to load Docker Engines.')
    });
  }

  selectEngine(id: number): void {
    this.selectedEngineId = id;
    this.loadContainers();
    this.loadImages();
  }

  testEngine(): void {
    this.http.post<any>(`${this.api}/api/v1/containers/engines/test`, {
      endpointUrl: this.engineForm.endpointUrl,
      privateHost: this.engineForm.privateHost
    }).subscribe({
      next: (res) => {
        if (res.data?.healthy) {
          this.statusMessage = `${res.data.message} (${res.data.version})`;
        } else {
          this.errorMessage = res.data?.message ?? 'Docker Engine test failed.';
        }
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Docker Engine test failed.')
    });
  }

  saveEngine(): void {
    this.http.post<any>(`${this.api}/api/v1/containers/engines`, this.engineForm).subscribe({
      next: () => {
        this.statusMessage = 'Docker Engine saved.';
        this.loadEngines();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to save Docker Engine.')
    });
  }

  checkHealth(id: number): void {
    this.http.post<any>(`${this.api}/api/v1/containers/engines/${id}/health-check`, {}).subscribe({
      next: () => this.loadEngines(),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Health check failed.')
    });
  }

  revokeEngine(id: number): void {
    this.http.post<any>(`${this.api}/api/v1/containers/engines/${id}/revoke`, {}).subscribe({
      next: () => this.loadEngines(),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Revoke failed.')
    });
  }

  loadContainers(): void {
    if (!this.selectedEngineId) return;
    this.http.get<any>(`${this.api}/api/v1/containers/engines/${this.selectedEngineId}/containers`).subscribe({
      next: (res) => (this.containers = res.data ?? []),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to load containers.')
    });
  }

  startContainer(containerId: string): void {
    if (!this.selectedEngineId) return;
    this.http.post<any>(`${this.api}/api/v1/containers/engines/${this.selectedEngineId}/containers/${containerId}/start`, {}).subscribe({
      next: () => this.loadContainers(),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to start container.')
    });
  }

  stopContainer(containerId: string): void {
    if (!this.selectedEngineId) return;
    this.http.post<any>(`${this.api}/api/v1/containers/engines/${this.selectedEngineId}/containers/${containerId}/stop`, {}).subscribe({
      next: () => this.loadContainers(),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to stop container.')
    });
  }

  loadLogs(containerId: string): void {
    if (!this.selectedEngineId) return;
    this.http.get<any>(`${this.api}/api/v1/containers/engines/${this.selectedEngineId}/containers/${containerId}/logs`).subscribe({
      next: (res) => (this.containerLogs = res.data?.logs ?? ''),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to load logs.')
    });
  }

  loadImages(): void {
    if (!this.selectedEngineId) return;
    this.http.get<any>(`${this.api}/api/v1/containers/engines/${this.selectedEngineId}/images`).subscribe({
      next: (res) => (this.images = res.data ?? []),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to load images.')
    });
  }
}
