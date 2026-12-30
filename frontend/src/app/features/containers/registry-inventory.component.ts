import { Component, inject, input, OnInit, output } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Observable } from 'rxjs';
import { ApiClientService } from '../../core/services/api-client.service';
import { CicdApiService } from '../../core/services/cicd-api.service';
import { ApiResponse } from '../../shared/models/api.model';
import { PersistedLocalImage } from '../../shared/models/docker-engine.model';

interface Profile {
  id: number; name: string; endpoint: string; kind: string; namespace: string | null; method: string;
  status: string; health: string; detail: string | null; catalog: string | null; lastDiscovery: string | null;
  privateHost: boolean; generation: number; credentialGeneration: number;
}
interface Repository { id: number; path: string; visibility: string; access: string; refreshed: string | null }
interface Run {
  id: number; operation: string; status: string; observed: number; failed: number; retrySeconds: number;
  error: string | null; completed: string; continuation: string | null; correlationId: string;
}
interface Descriptor { digest: string; mediaType: string; size: number; os: string; architecture: string; variant: string }
interface Manifest {
  digest: string; mediaType: string; manifestBytes: number; config: Descriptor | null; children: Descriptor[];
  layers: Descriptor[]; revision: string | null;
}
interface Match {
  localId: number; digest: string; checked: string;
  evidence: {localImage: string; repository: string; localPresent: boolean; qualifiedDigest: boolean;
    tagged: boolean; platform: string; platformDigest: string; configDigest: string; configMatch: boolean;
    status: string; verifiedAttempts: number[]};
}
type Section = 'REPOSITORIES' | 'TAGS' | 'MANIFESTS' | 'MATCHES' | 'RUNS';
type Operation = 'PROBE' | 'CATALOG' | 'TAGS' | 'RECONCILE';

@Component({
  selector: 'app-registry-inventory', standalone: true, imports: [FormsModule, DatePipe],
  templateUrl: './registry-inventory.component.html', styleUrl: '../cicd/integration.css'
})
export class RegistryInventoryComponent implements OnInit {
  private api = inject(ApiClientService);
  private lifecycle = inject(CicdApiService);
  private base = '/containers/registries';
  localImages = input<PersistedLocalImage[]>([]);
  changed = output<void>();
  providers = [
    {kind: 'OCI_GENERIC', title: 'Generic OCI', endpoint: ''},
    {kind: 'DOCKER_HUB', title: 'Docker Hub', endpoint: 'https://registry-1.docker.io'},
    {kind: 'GHCR', title: 'GitHub Container Registry', endpoint: 'https://ghcr.io'},
    {kind: 'QUAY', title: 'Quay.io', endpoint: 'https://quay.io'}
  ];
  provider = this.providers[0];
  endpoint = ''; name = ''; namespace = ''; username = ''; method = 'ANONYMOUS'; privateHost = false;
  profiles: Profile[] = [];
  selected?: Profile;
  repository?: Repository;
  repositories: Repository[] = [];
  tags: {tag: string; digest: string; lastSeen: string; changed: string}[] = [];
  manifests: {manifest: Manifest; verified: string}[] = [];
  matches: Match[] = [];
  runs: Run[] = [];
  section: Section = 'REPOSITORIES';
  busy = false; error = ''; message = ''; path = ''; localId = 0;
  page = 0; count = 0; lastRun?: Run;

  ngOnInit() { this.reload(); }

  private perform<T>(call: Observable<ApiResponse<T>>, done: (value: T) => void) {
    this.busy = true;
    this.error = '';
    call.subscribe({
      next: r => {
        this.busy = false;
        if (r.success && r.data != null) done(r.data);
        else this.error = 'Registry request failed. Check the connection settings.';
      },
      error: e => {
        this.busy = false;
        this.error = e.status === 403 ? 'Permission denied.' : 'Registry request failed. Check the connection and retry.';
      }
    });
  }

  reload(id = this.selected?.id) {
    this.perform(this.api.get<Profile[]>(this.base), rows => {
      this.profiles = rows;
      this.selected = rows.find(row => row.id === id) ?? rows[0];
      if (this.selected) this.show(this.section, this.page);
    });
  }

  select(profile: Profile) {
    this.selected = profile;
    this.repository = this.lastRun = undefined;
    this.message = this.path = '';
    this.localId = 0;
    this.show('REPOSITORIES');
  }

  register(secret: HTMLInputElement) {
    const payload = {name: this.name.trim(), kind: this.provider.kind, endpoint: this.endpoint.trim(),
      namespace: this.namespace.trim(), method: this.method, privateHost: this.privateHost,
      username: this.method === 'BASIC' ? this.username.trim() : null,
      secret: this.method === 'ANONYMOUS' ? null : secret.value};
    secret.value = '';
    this.perform(this.api.post<Profile>(this.base, payload), profile => {
      this.name = this.namespace = this.username = '';
      this.repository = this.lastRun = undefined;
      this.section = 'REPOSITORIES';
      this.page = 0;
      this.message = 'Registered. Approve private destinations before testing.';
      this.changed.emit();
      this.reload(profile.id);
    });
  }

  manage(action: 'approve' | 'rotate' | 'revoke', replacement?: HTMLInputElement) {
    const c = this.selected!;
    if (action === 'revoke' && !confirm('Revoke registry access for ' + c.name + '?')) return;
    const request = action === 'approve' ? this.lifecycle.approveConnection(c.id, c.privateHost)
      : action === 'rotate' ? this.lifecycle.rotateSecret(c.id, replacement!.value) : this.lifecycle.revokeConnection(c.id);
    if (replacement) replacement.value = '';
    this.perform(request, () => {
      this.changed.emit();
      this.message = 'Connection updated.';
      this.reload();
    });
  }

  configure(namespace: string) {
    this.perform(this.api.patch<Profile>(this.base + '/' + this.selected!.id, {namespace}), () => this.reload());
  }

  add() {
    this.perform(this.api.post<Repository>(this.base + '/' + this.selected!.id + '/repositories', {path: this.path.trim()}),
      repo => { this.path = ''; this.open(repo); });
  }

  open(repo: Repository) {
    this.repository = repo;
    this.show('TAGS');
  }

  run(operation: Operation, digest?: string) {
    this.message = '';
    this.perform(this.api.post<Run>(this.base + '/' + this.selected!.id + '/runs',
      {operation, repositoryId: this.repository?.id, localId: this.localId || null, digest}), run => {
      this.lastRun = run;
      this.section = operation === 'RECONCILE' ? 'MATCHES' : operation === 'CATALOG' ? 'REPOSITORIES'
        : operation === 'TAGS' ? 'TAGS' : 'RUNS';
      this.page = 0;
      this.reload();
    });
  }

  show(section: Section, page = 0) {
    this.section = section;
    this.page = page;
    this.count = 0;
    this.repositories = []; this.tags = []; this.manifests = []; this.matches = []; this.runs = [];
    const url = this.base + '/' + this.selected!.id + '/inventory?section=' + section + '&page=' + page
      + (this.repository ? '&repositoryId=' + this.repository.id : '');
    const load = <T>(save: (rows: T[]) => void) => this.perform(this.api.get<T[]>(url), rows => {
      this.count = rows.length;
      save(rows);
    });
    switch (section) {
      case 'REPOSITORIES': load<Repository>(rows => this.repositories = rows); break;
      case 'TAGS': load<typeof this.tags[number]>(rows => this.tags = rows); break;
      case 'MANIFESTS': load<typeof this.manifests[number]>(rows => this.manifests = rows); break;
      case 'MATCHES': load<Match>(rows => this.matches = rows); break;
      case 'RUNS': load<Run>(rows => this.runs = rows); break;
    }
  }
}
