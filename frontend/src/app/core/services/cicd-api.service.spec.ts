import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { ApiClientService } from './api-client.service';
import { CicdApiService } from './cicd-api.service';

describe('CicdApiService', () => {
  let service: CicdApiService;
  let apiClientSpy: jasmine.SpyObj<ApiClientService>;

  beforeEach(() => {
    apiClientSpy = jasmine.createSpyObj<ApiClientService>('ApiClientService', ['get', 'post']);
    apiClientSpy.get.and.returnValue(of({
      success: true,
      message: 'ok',
      data: [],
      timestamp: '2026-12-21T00:00:00Z',
      requestId: 'req-1'
    }));

    TestBed.configureTestingModule({
      providers: [
        CicdApiService,
        { provide: ApiClientService, useValue: apiClientSpy }
      ]
    });
    service = TestBed.inject(CicdApiService);
  });

  it('calls backend repository discovery endpoint for an installation', () => {
    service.discoverGitHubInstallationRepositories(10).subscribe();
    expect(apiClientSpy.get).toHaveBeenCalledWith('/cicd/github/installations/10/repositories');
  });

  it('calls employee directory endpoint for eligible employee lookup', () => {
    service.listEmployeeDirectory().subscribe();
    expect(apiClientSpy.get).toHaveBeenCalledWith('/employees/directory');
  });
});
