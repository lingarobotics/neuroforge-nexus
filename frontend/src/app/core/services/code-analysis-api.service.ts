import { inject, Injectable } from '@angular/core';
import { ApiClientService } from './api-client.service';
import { AnalysisReport, AnalysisRequest, AnalysisRun, ReportSection } from '../../shared/models/code-analysis.model';

@Injectable({ providedIn: 'root' })
export class CodeAnalysisApiService {
  private api = inject(ApiClientService);

  history(project: number) {
    return this.api.get<AnalysisRun[]>(`/code-analysis/projects/${project}/runs`);
  }

  report(project: number, run: number, section: ReportSection, page: number, file?: string, linePage = 1) {
    const detail = file ? '&file=' + encodeURIComponent(file) + '&linePage=' + linePage : '';
    return this.api.get<AnalysisReport>(
      `/code-analysis/projects/${project}/runs/${run}/report/${section}?page=${page}${detail}`);
  }

  start(project: number, body: AnalysisRequest) {
    return this.api.post<AnalysisRun>(`/code-analysis/projects/${project}/runs`, body);
  }

  measures(project: number, association: number) {
    return this.api.get<{component: {measures: {metric: string; value: string}[]}}>(
      `/code-analysis/projects/${project}/associations/${association}/measures`);
  }
}
