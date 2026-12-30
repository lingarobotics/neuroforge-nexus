import { Component, inject, input, output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Observable } from 'rxjs';
import { CicdApiService } from '../../core/services/cicd-api.service';
import { ApiResponse } from '../../shared/models/api.model';
import { ProviderConnectionDto } from '../../shared/models/cicd.model';

@Component({
  selector: 'app-provider-settings',
  imports: [FormsModule],
  styleUrl: './integration.css',
  template: `
    <details class="card">
      <summary>{{ type() === 'SONARQUBE' ? 'SonarQube' : 'Registry' }} connections ({{ connections().length }})</summary>
      <form #form="ngForm" (ngSubmit)="register()" class="controls">
        <label>Name<input required name="name" maxlength="150" [(ngModel)]="name"></label>
        <label>Server URL<input required name="url" type="url" [(ngModel)]="url"></label>
        @if (type() === 'DOCKER_REGISTRY') {
          <label>Username for basic authentication<input name="user" [(ngModel)]="username"></label>
        }
        <label>Token or password<input required type="password" autocomplete="new-password" name="token" [(ngModel)]="secret"></label>
        <label class="check"><input type="checkbox" name="private" [(ngModel)]="internal"> Private host</label>
        <button type="button" class="btn btn-outline" [disabled]="busy || internal || !url || !secret" (click)="test()">Test public server</button>
        <button class="btn btn-primary" [disabled]="busy || form.invalid">Register</button>
      </form>
      @if (internal) { <p>Register, approve the destination, then check its health.</p> }
      @if (error) { <p role="alert">{{ error }}</p> }
      <p role="status">{{ busy ? 'Contacting provider...' : message }}</p>
      @for (c of connections(); track c.id) {
        <article>
          <strong>{{ c.name }}</strong> · {{ c.baseUrl }} · {{ c.status }} · {{ c.lastHealthStatus }}
          @if (c.status !== 'REVOKED') {
            <div class="controls">
              @if (c.status === 'PENDING_APPROVAL') {
                <button class="btn btn-primary" [disabled]="busy" (click)="approve(c)">Approve destination</button>
              } @else {
                <button class="btn btn-outline" [disabled]="busy" (click)="health(c.id)">Check health</button>
              }
              <label>Replacement credential<input #replacement ngModel type="password" autocomplete="new-password"></label>
              <button class="btn btn-outline" [disabled]="busy || !replacement.value.trim()"
                (click)="rotate(c.id, replacement.value); replacement.value=''">Rotate</button>
              <button class="btn btn-danger" [disabled]="busy" (click)="revoke(c)">Revoke</button>
            </div>
          }
        </article>
      } @empty { <p>Register a connection to start.</p> }
    </details>`
})
export class ProviderSettingsComponent {
  private api = inject(CicdApiService);
  type = input.required<'SONARQUBE' | 'DOCKER_REGISTRY'>();
  connections = input.required<ProviderConnectionDto[]>();
  changed = output<void>();
  name = ''; url = ''; username = ''; secret = ''; internal = false;
  busy = false; error = ''; message = '';

  private payload() {
    return {name: this.name.trim(), baseUrl: this.url.trim(), privateHost: this.internal, providerType: this.type(),
      usernameOrAppId: this.username.trim() || undefined, authType: this.username ? 'REGISTRY_BASIC' : 'TOKEN',
      secretCredential: this.secret};
  }

  register() {
    this.perform(this.api.registerConnection(this.payload()));
    this.secret = '';
  }
  test() {
    this.error = this.message = '';
    this.busy = true;
    this.api.testConnection(this.payload()).subscribe({
      next: r => {
        this.busy = false;
        if (r.success && r.data?.healthy) this.message = r.data.message;
        else this.error = r.data?.message ?? 'Connection failed.';
      }, error: () => this.failed()
    });
    this.secret = '';
  }
  approve(c: ProviderConnectionDto) { this.perform(this.api.approveConnection(c.id, c.privateHost)); }
  health(id: number) { this.perform(this.api.checkConnectionHealth(id)); }
  rotate(id: number, secret: string) { if (secret) this.perform(this.api.rotateSecret(id, secret)); }
  revoke(c: ProviderConnectionDto) {
    if (confirm('Revoke ' + c.name + '?')) this.perform(this.api.revokeConnection(c.id));
  }
  private failed() { this.busy = false; this.error = 'Provider request failed. Check permissions and configuration.'; }
  private perform(request: Observable<ApiResponse<ProviderConnectionDto>>) {
    this.error = this.message = '';
    this.busy = true;
    request.subscribe({next: r => {
      this.busy = false;
      if (!r.data || !r.success) return this.failed();
      this.message = r.message;
      this.changed.emit();
    }, error: () => this.failed()});
  }
}
