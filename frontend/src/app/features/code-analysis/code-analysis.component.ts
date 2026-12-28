import { CommonModule } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Component, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';

type CodeAnalysisTab = 'overview' | 'connections' | 'run' | 'history' | 'metrics';

@Component({
  selector: 'app-code-analysis',
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div class="page-shell">
      <header class="page-header">
        <div>
          <h1>Code Analysis</h1>
          <p class="subtitle">Standalone SonarQube server connections, independent scanner runs, quality gates, and code metrics.</p>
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
        <button type="button" class="tab-btn" [class.active]="activeTab === 'connections'" (click)="activeTab = 'connections'">SonarQube Connections</button>
        <button type="button" class="tab-btn" [class.active]="activeTab === 'run'" (click)="activeTab = 'run'">Run Analysis</button>
        <button type="button" class="tab-btn" [class.active]="activeTab === 'history'" (click)="activeTab = 'history'">Analysis History</button>
        <button type="button" class="tab-btn" [class.active]="activeTab === 'metrics'" (click)="activeTab = 'metrics'">Quality Gates &amp; Metrics</button>
      </nav>

      @if (activeTab === 'overview') {
        <section class="card-grid">
          <div class="card">
            <h3>SonarQube Servers</h3>
            <p class="metric">{{ connections.length }}</p>
          </div>
          <div class="card">
            <h3>Standalone Runs</h3>
            <p class="metric">{{ runs.length }}</p>
          </div>
          <div class="card">
            <h3>Project Associations</h3>
            <p class="metric">{{ associations.length }}</p>
          </div>
        </section>
      }

      @if (activeTab === 'connections') {
        <section class="card">
          <h3>Add SonarQube Server</h3>
          <div class="form-grid">
            <input [(ngModel)]="connForm.name" placeholder="Connection Name" />
            <input [(ngModel)]="connForm.baseUrl" placeholder="SonarQube URL (e.g. http://sonarqube:9000)" />
            <input [(ngModel)]="connForm.secretCredential" type="password" placeholder="SonarQube Token" />
            <label><input type="checkbox" [(ngModel)]="connForm.privateHost" /> Private / Internal Host</label>
          </div>
          <div class="actions">
            <button type="button" class="btn btn-secondary" (click)="testConnection()">Test Connection</button>
            <button type="button" class="btn btn-primary" (click)="saveConnection()">Save Connection</button>
          </div>
        </section>

        <section class="card">
          <h3>Configured SonarQube Servers</h3>
          @if (connections.length === 0) {
            <p class="muted">No SonarQube connections configured.</p>
          } @else {
            <table class="data-table">
              <thead>
                <tr><th>Name</th><th>URL</th><th>Status</th><th>Health</th><th>Actions</th></tr>
              </thead>
              <tbody>
                @for (c of connections; track c.id) {
                  <tr>
                    <td>{{ c.name }}</td>
                    <td>{{ c.baseUrl }}</td>
                    <td>{{ c.status }}</td>
                    <td>{{ c.lastHealthStatus }}</td>
                    <td>
                      <button type="button" class="btn btn-sm" (click)="checkHealth(c.id)">Health Check</button>
                      <button type="button" class="btn btn-sm btn-danger" (click)="revokeConnection(c.id)">Revoke</button>
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          }
        </section>
      }

      @if (activeTab === 'run') {
        <section class="card">
          <h3>Start Independent Code Analysis</h3>
          <div class="form-grid">
            <input [(ngModel)]="selectedProjectId" type="number" placeholder="Project ID" (change)="loadProjectData()" />
            <input [(ngModel)]="runForm.associationId" type="number" placeholder="SonarQube Association ID" />
            <input [(ngModel)]="runForm.repositoryIntegrationId" type="number" placeholder="Repository Integration ID" />
            <input [(ngModel)]="runForm.branch" placeholder="Branch (e.g. main)" />
            <input [(ngModel)]="runForm.commitSha" placeholder="Commit SHA (optional)" />
          </div>
          <div class="actions">
            <button type="button" class="btn btn-primary" (click)="startAnalysis()">Start Analysis</button>
          </div>
        </section>
      }

      @if (activeTab === 'history') {
        <section class="card">
          <h3>Standalone Analysis Runs</h3>
          @if (runs.length === 0) {
            <p class="muted">No standalone analysis runs recorded.</p>
          } @else {
            <table class="data-table">
              <thead>
                <tr><th>ID</th><th>Project Key</th><th>Branch</th><th>Status</th><th>CE Task</th><th>Started</th></tr>
              </thead>
              <tbody>
                @for (r of runs; track r.id) {
                  <tr>
                    <td>#{{ r.id }}</td>
                    <td>{{ r.sonarProjectKey }}</td>
                    <td>{{ r.branch }}</td>
                    <td>{{ r.status }}</td>
                    <td>{{ r.ceTaskId || '-' }}</td>
                    <td>{{ r.startedAt || '-' }}</td>
                  </tr>
                }
              </tbody>
            </table>
          }
        </section>
      }

      @if (activeTab === 'metrics') {
        <section class="card">
          <h3>Quality Gates &amp; Code Metrics</h3>
          <div class="actions">
            <input [(ngModel)]="metricsAssociationId" type="number" placeholder="Association ID" />
            <button type="button" class="btn btn-primary" (click)="loadMeasures()">Load Metrics</button>
          </div>
          @if (measures) {
            <pre class="code-block">{{ measures | json }}</pre>
          }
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
    .actions { display: flex; gap: 0.5rem; align-items: center; flex-wrap: wrap; }
    .data-table { width: 100%; border-collapse: collapse; }
    .data-table th, .data-table td { padding: 0.5rem; border-bottom: 1px solid #e2e8f0; text-align: left; }
    .alert { padding: 0.75rem 1rem; border-radius: 6px; }
    .alert-error { background: #fef2f2; color: #991b1b; }
    .alert-success { background: #f0fdf4; color: #166534; }
    .code-block { background: #0f172a; color: #e2e8f0; padding: 1rem; border-radius: 6px; overflow: auto; }
  `]
})
export class CodeAnalysisComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly api = '';

  activeTab: CodeAnalysisTab = 'overview';
  connections: any[] = [];
  associations: any[] = [];
  runs: any[] = [];
  measures: any = null;
  selectedProjectId = 1;
  metricsAssociationId: number | null = null;
  statusMessage: string | null = null;
  errorMessage: string | null = null;

  connForm = {
    name: '',
    baseUrl: '',
    secretCredential: '',
    privateHost: false
  };

  runForm = {
    associationId: null as number | null,
    repositoryIntegrationId: null as number | null,
    branch: 'main',
    commitSha: ''
  };

  ngOnInit(): void {
    this.loadConnections();
    this.loadProjectData();
  }

  loadConnections(): void {
    this.http.get<any>(`${this.api}/api/v1/cicd/connections?providerType=SONARQUBE`).subscribe({
      next: (res) => (this.connections = res.data ?? []),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to load SonarQube connections.')
    });
  }

  loadProjectData(): void {
    if (!this.selectedProjectId) return;
    this.http.get<any>(`${this.api}/api/v1/code-analysis/projects/${this.selectedProjectId}/runs`).subscribe({
      next: (res) => (this.runs = res.data ?? []),
      error: () => {}
    });
    this.http.get<any>(`${this.api}/api/v1/cicd/projects/${this.selectedProjectId}/sonarqube/associations`).subscribe({
      next: (res) => (this.associations = res.data ?? []),
      error: () => {}
    });
  }

  testConnection(): void {
    this.errorMessage = null;
    this.statusMessage = null;
    this.http.post<any>(`${this.api}/api/v1/cicd/connections/test`, {
      providerType: 'SONARQUBE',
      baseUrl: this.connForm.baseUrl,
      authType: 'TOKEN',
      secretCredential: this.connForm.secretCredential,
      privateHost: this.connForm.privateHost
    }).subscribe({
      next: (res) => {
        const result = res.data;
        if (result?.healthy) {
          this.statusMessage = result.message;
        } else {
          this.errorMessage = result?.message ?? 'Connection test failed.';
        }
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Connection test failed.')
    });
  }

  saveConnection(): void {
    this.errorMessage = null;
    this.http.post<any>(`${this.api}/api/v1/cicd/connections`, {
      name: this.connForm.name,
      providerType: 'SONARQUBE',
      baseUrl: this.connForm.baseUrl,
      authType: 'TOKEN',
      secretCredential: this.connForm.secretCredential,
      privateHost: this.connForm.privateHost
    }).subscribe({
      next: () => {
        this.statusMessage = 'SonarQube connection saved.';
        this.loadConnections();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to save connection.')
    });
  }

  checkHealth(id: number): void {
    this.http.post<any>(`${this.api}/api/v1/cicd/connections/${id}/health-check`, {}).subscribe({
      next: () => {
        this.statusMessage = 'Health check completed.';
        this.loadConnections();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Health check failed.')
    });
  }

  revokeConnection(id: number): void {
    this.http.post<any>(`${this.api}/api/v1/cicd/connections/${id}/revoke`, {}).subscribe({
      next: () => {
        this.statusMessage = 'Connection revoked.';
        this.loadConnections();
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to revoke connection.')
    });
  }

  startAnalysis(): void {
    this.errorMessage = null;
    this.http.post<any>(`${this.api}/api/v1/code-analysis/projects/${this.selectedProjectId}/runs`, this.runForm).subscribe({
      next: () => {
        this.statusMessage = 'Code analysis run initiated.';
        this.loadProjectData();
        this.activeTab = 'history';
      },
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to start code analysis.')
    });
  }

  loadMeasures(): void {
    if (!this.metricsAssociationId) return;
    this.http.get<any>(`${this.api}/api/v1/code-analysis/projects/${this.selectedProjectId}/associations/${this.metricsAssociationId}/measures`).subscribe({
      next: (res) => (this.measures = res.data),
      error: (err) => (this.errorMessage = err?.error?.message ?? 'Failed to load metrics.')
    });
  }
}
