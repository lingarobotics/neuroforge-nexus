import { inject, Injectable } from '@angular/core';
import { ApiClientService } from './api-client.service';
import {
  AvailabilityReport,
  CollectionRun,
  ContainerMetricPoint,
  ContainerSummary,
  Engine,
  EngineRequest,
  InfrastructureOverview,
  LifecycleEvent,
  LocalImage,
  PageResponse,
  PersistedContainer,
  PersistedLocalImage,
  ProvenanceReport
} from '../../shared/models/docker-engine.model';

@Injectable({ providedIn: 'root' })
export class DockerEngineApiService {
  private api = inject(ApiClientService);
  private base = '/containers';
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

  overview() { return this.api.get<InfrastructureOverview>(`${this.base}/overview`); }
  setMonitoring(id: number, enabled: boolean) {
    return this.api.post<Engine>(`${this.path}/${id}/monitoring?enabled=${enabled}`, {});
  }
  collectNow(id: number) { return this.api.post<CollectionRun>(`${this.path}/${id}/collect-now`, {}); }
  collectionRuns(id: number) { return this.api.get<CollectionRun[]>(`${this.path}/${id}/collection-runs`); }
  inventoryContainers(engineId?: number, state?: string, page = 0, size = 25) {
    const params = new URLSearchParams({page: String(page), size: String(size)});
    if (engineId) params.set('engineId', String(engineId));
    if (state) params.set('state', state);
    return this.api.get<PageResponse<PersistedContainer>>(`${this.base}/inventory/containers?${params}`);
  }
  containerMetrics(observationId: number) {
    return this.api.get<ContainerMetricPoint[]>(`${this.base}/inventory/containers/${observationId}/metrics`);
  }
  containerEvents(observationId: number) {
    return this.api.get<LifecycleEvent[]>(`${this.base}/inventory/containers/${observationId}/events`);
  }
  inventoryImages(engineId?: number, page = 0, size = 25) {
    const params = new URLSearchParams({page: String(page), size: String(size)});
    if (engineId) params.set('engineId', String(engineId));
    return this.api.get<PageResponse<PersistedLocalImage>>(`${this.base}/inventory/images?${params}`);
  }
  imageProvenance(observationId: number) {
    return this.api.get<ProvenanceReport>(`${this.base}/inventory/images/${observationId}/provenance`);
  }
  imageAvailability(observationId: number) {
    return this.api.get<AvailabilityReport>(`${this.base}/inventory/images/${observationId}/availability`);
  }
}
