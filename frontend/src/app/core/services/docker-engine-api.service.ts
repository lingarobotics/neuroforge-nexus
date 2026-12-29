import { inject, Injectable } from '@angular/core';
import { ApiClientService } from './api-client.service';
import { EngineRequest, Engine, LocalImage, ContainerSummary } from '../../shared/models/docker-engine.model';

@Injectable({ providedIn: 'root' })
export class DockerEngineApiService {
  private api = inject(ApiClientService);
  private path = '/containers/engines';

  list() { return this.api.get<Engine[]>(this.path); }
  register(body: EngineRequest) { return this.api.post<Engine>(this.path, body); }
  test({name, ...body}: EngineRequest) {
    return this.api.post<{healthy: boolean; message: string; version?: string}>(this.path + '/test', body);
  }
  action(id: number, operation: 'approve' | 'health-check' | 'revoke') {
    return this.api.post<Engine>(`${this.path}/${id}/${operation}`, {});
  }
  images(id: number) { return this.api.get<LocalImage[]>(`${this.path}/${id}/images`); }
  containers(id: number) { return this.api.get<ContainerSummary[]>(`${this.path}/${id}/containers`); }
}
