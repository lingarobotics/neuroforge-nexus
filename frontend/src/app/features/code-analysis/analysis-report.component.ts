import { Component, DestroyRef, inject, Input, OnInit } from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { CodeAnalysisApiService } from '../../core/services/code-analysis-api.service';
import { AnalysisReport, AnalysisRun, ReportSection } from '../../shared/models/code-analysis.model';

@Component({
  selector: 'app-analysis-report', standalone: true, imports: [DatePipe],
  templateUrl: './analysis-report.component.html',
  styleUrls: ['../cicd/integration.css', './analysis-report.component.css']
})
export class AnalysisReportComponent implements OnInit {
  @Input({required: true}) run!: AnalysisRun;
  private api = inject(CodeAnalysisApiService);
  private destroy = inject(DestroyRef);
  private request = 0;
  readonly sections: {id: ReportSection; label: string}[] = [
    {id: 'GATE', label: 'Quality gate'}, {id: 'ISSUES', label: 'Open issues'},
    {id: 'FILES', label: 'Coverage and duplication'}, {id: 'HOTSPOTS', label: 'Security hotspots'},
    {id: 'HISTORY', label: 'Project history'}
  ];
  section: ReportSection = 'GATE';
  data?: AnalysisReport;
  error = '';
  page = 1;
  linePage = 1;
  file?: string;
  path?: string;

  ngOnInit() { this.load('GATE'); }

  load(section: ReportSection, page = 1, linePage = 1) {
    const seq = ++this.request;
    this.section = section;
    this.page = page;
    this.linePage = linePage;
    this.data = undefined;
    this.error = '';
    this.api.report(this.run.projectId, this.run.id, section, page, section === 'LINES' ? this.file : undefined, linePage)
      .pipe(takeUntilDestroyed(this.destroy)).subscribe({
        next: result => {
          if (seq !== this.request) return;
          if (result.success && result.data) this.data = result.data;
          else this.error = 'The report section is unavailable.';
        },
        error: err => {
          if (seq !== this.request) return;
          this.error = err.status === 403 ? 'You do not have access to this project.' :
            'Could not load this section. Check the SonarQube connection and permissions.';
        }
      });
  }

  showLines(row: Record<string, string | undefined>) {
    this.file = row.key;
    this.path = row.path;
    this.load('LINES', this.page);
  }

  move(step: number) {
    if (this.section === 'LINES') this.load('LINES', this.page, this.linePage + step);
    else this.load(this.section, this.page + step);
  }

  percent(value?: string) { return value == null ? '—' : value + '%'; }
}
