import { Component, inject, OnInit } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { AuthStateService } from '../../core/auth/auth-state.service';
import { CicdApiService } from '../../core/services/cicd-api.service';
import { DockerEngineApiService } from '../../core/services/docker-engine-api.service';
import { Milestone2ApiService } from '../../core/services/milestone2-api.service';
import { ProjectDto } from '../../shared/models/auth.model';
import { ContainerImageDto, ContainerImageRepoDto, isAnalysisPipeline, PipelineDto, ProviderConnectionDto, RepositoryIntegrationDto } from '../../shared/models/cicd.model';
import { AvailabilityReport, ContainerMetricPoint, ContainerSummary, Engine, EngineRequest, InfrastructureOverview, LocalImage, PersistedContainer, PersistedLocalImage, ProvenanceReport, Publication } from '../../shared/models/docker-engine.model';
import { RegistryInventoryComponent } from './registry-inventory.component';
import { ResourceChartComponent } from './shared/resource-chart.component';

@Component({
  selector: 'app-container-management', standalone: true,
  imports: [FormsModule, DatePipe, DecimalPipe, RouterLink, RegistryInventoryComponent, ResourceChartComponent],
  templateUrl: './container-management.component.html', styleUrl: '../cicd/integration.css'
})
export class ContainerManagementComponent implements OnInit {
  private api = inject(DockerEngineApiService);
  private hub = inject(CicdApiService);
  private projectsApi = inject(Milestone2ApiService);
  private route = inject(ActivatedRoute);
  private roles = inject(AuthStateService).getRoles();
  admin = this.roles.includes('ADMIN');
  operator = this.admin || this.roles.includes('DEVOPS_ENGINEER') || this.roles.includes('PROJECT_MANAGER');
  engines: Engine[] = [];
  images: LocalImage[] = [];
  containers: ContainerSummary[] = [];
  overview: InfrastructureOverview | null = null;
  persistedContainers: PersistedContainer[] = [];
  persistedImages: PersistedLocalImage[] = [];
  selectedMetrics: ContainerMetricPoint[] = [];
  selectedContainerId = 0;
  selectedProvenance: ProvenanceReport | null = null;
  selectedAvailability: AvailabilityReport | null = null;
  engine = 0; engineError = ''; engineMessage = ''; engineBusy = false; inventoryLoading = false;
  private inventoryRequest = 0;
  form: EngineRequest = {name: '', endpointUrl: '', connectionType: 'REMOTE_TLS', tlsEnabled: true,
    caCert: '', clientCert: '', clientKey: '', privateHost: true, environmentClass: 'LOCAL', endpointKind: 'REMOTE_ENGINE'};
  projects: ProjectDto[] = [];
  registries: ProviderConnectionDto[] = [];
  repos: RepositoryIntegrationDto[] = [];
  mappings: ContainerImageRepoDto[] = [];
  artifacts: ContainerImageDto[] = [];
  publications: Publication[] = [];
  pipelines: PipelineDto[] = [];
  project = 0; registry = 0; repo = 0; path = ''; loading = true; busy = false; error = ''; message = '';
  private request = 0;
  states = {REPORTED: 'Publication reported', VERIFIED: 'Verified publication',
    FAILED: 'Verification failed', UNAVAILABLE: 'Temporarily unavailable'};

  ngOnInit() {
    if (this.admin) this.loadEngines();
    this.loadProjects();
  }

  loadProjects() {
    this.projectsApi.getProjects().subscribe({next: r => {
      if (!r.success || !r.data) return this.fail({});
      this.projects = r.data.filter(p => p.status === 'ACTIVE');
      const id = Number(this.route.snapshot.queryParamMap.get('project'));
      this.project = this.projects.find(p => p.id === id)?.id ?? this.projects[0]?.id ?? 0;
      this.load();
    }, error: e => this.fail(e)});
  }

  loadEngines() {
    this.engineBusy = true;
    this.engineError = '';
    this.api.list().subscribe({next: r => {
      if (!r.success || !r.data) return this.engineFailed();
      this.engines = r.data;
      this.engineBusy = false;
      this.loadObservability();
    }, error: () => this.engineFailed()});
  }

  loadObservability() {
    forkJoin({
      overview: this.api.overview(),
      containers: this.api.inventoryContainers(undefined, undefined, 0, 25),
      images: this.api.inventoryImages(undefined, 0, 25)
    }).subscribe({
      next: res => {
        if (res.overview.success && res.overview.data) this.overview = res.overview.data;
        if (res.containers.success && Array.isArray(res.containers.data?.content)) {
          this.persistedContainers = res.containers.data.content;
        }
        if (res.images.success && Array.isArray(res.images.data?.content)) {
          this.persistedImages = res.images.data.content;
        }
      },
      error: () => { /* Non-fatal if observability tables are empty */ }
    });
  }

  toggleMonitoring(e: Engine) {
    this.engineBusy = true;
    this.api.setMonitoring(e.id, !e.monitoringEnabled).subscribe({
      next: r => {
        this.engineBusy = false;
        if (r.success) { this.engineMessage = r.message; this.loadEngines(); }
      },
      error: () => this.engineFailed()
    });
  }

  collectNow(e: Engine) {
    this.engineBusy = true;
    this.api.collectNow(e.id).subscribe({
      next: r => {
        this.engineBusy = false;
        if (r.success) { this.engineMessage = 'Collection ' + (r.data?.status ?? 'done'); this.loadEngines(); }
      },
      error: () => this.engineFailed()
    });
  }

  inspectMetrics(observationId: number) {
    this.selectedContainerId = observationId;
    this.api.containerMetrics(observationId).subscribe({
      next: r => { if (r.success && r.data) this.selectedMetrics = r.data; }
    });
  }

  inspectImageProvenance(observationId: number) {
    forkJoin({
      prov: this.api.imageProvenance(observationId),
      avail: this.api.imageAvailability(observationId)
    }).subscribe({
      next: res => {
        if (res.prov.success && res.prov.data) this.selectedProvenance = res.prov.data;
        if (res.avail.success && res.avail.data) this.selectedAvailability = res.avail.data;
      }
    });
  }

  get validEngine() {
    const {name, endpointUrl, caCert, clientCert, clientKey} = this.form;
    return /^https:\/\/[^/]+\/?$/.test(endpointUrl) &&
      [name, caCert, clientCert, clientKey].every(value => !!value?.trim());
  }

  save(test: boolean) {
    if (!this.admin || this.engineBusy || !this.validEngine || (test && this.form.privateHost)) return;
    const body = {...this.form};
    this.form.caCert = this.form.clientCert = this.form.clientKey = '';
    this.engineBusy = true;
    this.engineMessage = this.engineError = '';
    if (test) {
      this.api.test(body).subscribe({next: r => {
        this.engineBusy = false;
        if (r.success && r.data?.healthy) this.engineMessage = 'Compatible Docker Engine ' + r.data.version;
        else this.engineError = r.data?.message ?? 'Test failed.';
      }, error: () => this.engineFailed()});
    } else {
      this.api.register(body).subscribe({next: r => {
        if (!r.success || !r.data) return this.engineFailed();
        this.engineMessage = 'Registered. Review the endpoint before approval.';
        this.loadEngines();
      }, error: () => this.engineFailed()});
    }
  }

  action(e: Engine, operation: 'approve' | 'health-check' | 'revoke') {
    if (operation === 'revoke' && !confirm('Revoke ' + e.name + '?')) return;
    this.engineBusy = true;
    this.engineMessage = this.engineError = '';
    this.api.action(e.id, operation).subscribe({next: r => {
      if (!r.data || !r.success) return this.engineFailed();
      if (operation === 'revoke' && e.id === this.engine) this.inventory(0);
      this.engineMessage = r.message;
      this.loadEngines();
    }, error: () => this.engineFailed()});
  }

  inventory(id: number) {
    this.engine = id;
    const seq = ++this.inventoryRequest;
    this.containers = [];
    this.images = [];
    this.engineError = '';
    this.inventoryLoading = !!id;
    if (!id) return;
    forkJoin({images: this.api.images(id), containers: this.api.containers(id)}).subscribe({
      next: data => {
        if (seq !== this.inventoryRequest) return;
        if (!data.images.success || !data.containers.success || !data.images.data || !data.containers.data) return this.engineFailed();
        this.images = data.images.data;
        this.containers = data.containers.data;
        this.inventoryLoading = false;
      }, error: () => { if (seq === this.inventoryRequest) this.engineFailed(); }
    });
  }

  private engineFailed() {
    this.engineBusy = this.inventoryLoading = false;
    this.engineMessage = '';
    this.engineError = 'Engine request failed. Check approval, TLS credentials and connectivity.';
  }

  load() {
    const seq = ++this.request;
    const id = this.project;
    this.error = '';
    this.loading = !!id;
    if (!id) return;
    forkJoin({registries: this.hub.listConnections('DOCKER_REGISTRY'), repos: this.hub.listProjectRepositories(id),
      mappings: this.hub.listImageRepositories(id), artifacts: this.hub.listImages(id),
      publications: this.hub.publications(id), pipelines: this.hub.listPipelines(id)}).subscribe({next: data => {
      if (seq !== this.request) return;
      if (Object.values(data).some(r => !r.success || !r.data)) return this.fail({});
      this.registries = data.registries.data ?? [];
      this.repos = (data.repos.data ?? []).filter(r => r.status === 'ACTIVE');
      this.mappings = data.mappings.data ?? [];
      this.artifacts = data.artifacts.data ?? [];
      this.publications = data.publications.data ?? [];
      this.pipelines = (data.pipelines.data ?? []).filter(p => p.enabled && p.approvalStatus === 'APPROVED' && p.imageRepositoryId && !isAnalysisPipeline(p));
      this.loading = false;
    }, error: e => { if (seq === this.request) this.fail(e); }});
  }

  associate() {
    if (!this.repo || !this.registry || !this.path.trim()) return;
    this.busy = true;
    this.hub.associateImageRepository(this.project, {repositoryIntegrationId: this.repo, registryConnectionId: this.registry,
      imageRepository: this.path.trim(), discoveryMode: 'MANUAL_VERIFIED'}).subscribe({
      next: r => this.done(r.success && !!r.data, r.message), error: e => this.fail(e)});
  }
  discover(id: number) {
    this.busy = true;
    this.hub.discoverImages(id).subscribe({next: r => this.done(r.success && !!r.data, r.message), error: e => this.fail(e)});
  }
  publish(p: PipelineDto) {
    if (!confirm('Trigger ' + p.name + ' on ' + p.branch + '? This pipeline can publish to the registry.')) return;
    this.busy = true;
    this.hub.triggerBuild(p.id, p.branch).subscribe({next: r => this.done(r.success && !!r.data,
      'Build attempt #' + r.data?.id + ' · ' + r.data?.status), error: e => this.fail(e)});
  }
  private done(ok: boolean, message: string) {
    if (!ok) return this.fail({});
    this.message = message;
    this.busy = false;
    this.load();
  }
  private fail(e: {status?: number}) {
    this.loading = this.busy = false;
    this.message = '';
    this.error = e.status === 403 ? 'You do not have permission for this operation.' :
      'Could not complete the registry request. Check the connection and project settings.';
  }
}
