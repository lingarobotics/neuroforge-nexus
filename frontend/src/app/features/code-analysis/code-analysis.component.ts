import { Component, DestroyRef, inject, OnInit } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { forkJoin, timer } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AuthStateService } from '../../core/auth/auth-state.service';
import { CicdApiService } from '../../core/services/cicd-api.service';
import { CodeAnalysisApiService } from '../../core/services/code-analysis-api.service';
import { Milestone2ApiService } from '../../core/services/milestone2-api.service';
import { AnalysisRun } from '../../shared/models/code-analysis.model';
import { ProjectDto } from '../../shared/models/auth.model';
import { ProviderConnectionDto, RepositoryIntegrationDto, SonarAnalysisDto, SonarAssociationDto, PipelineDto, isAnalysisPipeline } from '../../shared/models/cicd.model';
import { ProviderSettingsComponent } from '../cicd/provider-settings.component';
import { AnalysisReportComponent } from './analysis-report.component';

@Component({
  selector: 'app-code-analysis', standalone: true,
  imports: [DatePipe, FormsModule, RouterLink, ProviderSettingsComponent, AnalysisReportComponent],
  templateUrl: './code-analysis.component.html', styleUrl: '../cicd/integration.css'
})
export class CodeAnalysisComponent implements OnInit {
  private api = inject(CodeAnalysisApiService);
  private hub = inject(CicdApiService);
  private projectsApi = inject(Milestone2ApiService);
  private route = inject(ActivatedRoute);
  private roles = inject(AuthStateService).getRoles();
  private destroy = inject(DestroyRef);
  private request = 0;
  admin = this.roles.includes('ADMIN');
  operator = this.admin || this.roles.includes('PROJECT_MANAGER') || this.roles.includes('DEVOPS_ENGINEER');
  projects: ProjectDto[] = [];
  connections: ProviderConnectionDto[] = [];
  repositories: RepositoryIntegrationDto[] = [];
  mappings: SonarAssociationDto[] = [];
  pipelines: PipelineDto[] = [];
  runs: AnalysisRun[] = [];
  reportRun: number | null = null;
  results: SonarAnalysisDto[] = [];
  metrics: {metric: string; value: string}[] = [];
  project = 0; repo = 0; server = 0; mapping = 0; pipeline = 0;
  key = ''; error = ''; message = ''; busy = false; loading = true;
  private metricsRequest = 0;

  loadProjects() {
    this.projectsApi.getProjects().subscribe({next: r => {
      if (!r.success || !r.data) return this.fail({});
      this.projects = r.data.filter(p => p.status === 'ACTIVE');
      const preferred = Number(this.route.snapshot.queryParamMap.get('project'));
      this.project = this.projects.find(p => p.id === preferred)?.id ?? this.projects[0]?.id ?? 0;
      this.load();
    }, error: e => this.fail(e)});
  }

  ngOnInit() {
    this.loadProjects();
    timer(12000, 12000).pipe(takeUntilDestroyed(this.destroy)).subscribe(() => {
      if (!this.busy && !this.loading && !this.error && this.runs.some(r => ['QUEUED', 'RUNNING', 'SUBMITTED'].includes(r.status))) this.load(true);
    });
  }

  get choices() {
    return this.pipelines.filter(p => p.enabled && p.approvalStatus === 'APPROVED' &&
      p.repositoryIntegrationId === this.repo && p.sonarqubeAssociationId === this.mapping && !p.imageRepositoryId &&
      isAnalysisPipeline(p));
  }

  changeProject() {
    this.reportRun = null;
    this.repo = this.mapping = this.pipeline = this.server = 0;
    this.key = this.message = '';
    this.clearMetrics();
    this.load();
  }

  load(quiet = false) {
    const id = this.project;
    const seq = ++this.request;
    this.error = '';
    this.loading = !quiet;
    if (!id) { this.loading = false; return; }
    forkJoin({
      servers: this.hub.listConnections('SONARQUBE'), repos: this.hub.listProjectRepositories(id),
      mappings: this.hub.listSonarAssociations(id), runs: this.api.history(id),
      results: this.hub.listSonarAnalyses(id), pipelines: this.hub.listPipelines(id)
    }).subscribe({next: data => {
      if (seq !== this.request) return;
      if (Object.values(data).some(r => !r.success || !r.data)) return this.fail({});
      this.connections = data.servers.data ?? [];
      this.repositories = (data.repos.data ?? []).filter(r => r.status === 'ACTIVE');
      this.mappings = data.mappings.data ?? [];
      this.runs = data.runs.data ?? [];
      this.results = data.results.data ?? [];
      this.pipelines = data.pipelines.data ?? [];
      this.loading = false;
    }, error: e => { if (seq === this.request) this.fail(e); }});
  }

  associate() {
    if (!this.repo || !this.server || !this.key.trim() || this.busy) return;
    this.busy = true;
    this.hub.associateSonarProject(this.project, {connectionId: this.server, repositoryIntegrationId: this.repo,
      sonarProjectKey: this.key.trim(), sonarProjectName: this.key.trim(), discoveryMode: 'MANUAL_VERIFIED'})
      .subscribe({next: r => {
        if (!r.success || !r.data) return this.fail({});
        this.mapping = r.data.id;
        this.busy = false;
        this.message = 'Project associated. Select its approved analysis job.';
        this.load();
      }, error: e => this.fail(e)});
  }

  start() {
    const p = this.choices.find(x => x.id === this.pipeline);
    if (!p || this.busy || !this.operator) return;
    this.busy = true;
    this.message = '';
    this.api.start(this.project, {branch: p.branch, pipelineId: p.id, repositoryIntegrationId: this.repo,
      associationId: this.mapping}).subscribe({next: r => {
        if (!r.success || !r.data) return this.fail({});
        this.busy = false;
        this.message = 'Analysis #' + r.data.id + ' · ' + r.data.status;
        this.load();
      }, error: e => this.fail(e)});
  }

  clearMetrics() { this.metricsRequest++; this.metrics = []; }
  measures(id: number) {
    const seq = ++this.metricsRequest;
    this.api.measures(this.project, id).subscribe({next: r => {
      if (seq !== this.metricsRequest) return;
      if (!r.success || !r.data?.component?.measures) return this.fail({});
      this.metrics = r.data.component.measures;
    }, error: e => { if (seq === this.metricsRequest) this.fail(e); }});
  }

  private fail(e: {status?: number}) {
    this.loading = this.busy = false;
    this.message = '';
    this.error = e.status === 403 ? 'You do not have access to this operation.' :
      'Analysis request failed. Check the project, approved job and provider connection.';
  }
}
