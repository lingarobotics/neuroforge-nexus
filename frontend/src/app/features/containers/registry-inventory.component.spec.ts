import {TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {AuthStateService} from '../../core/auth/auth-state.service';
import {ContainerManagementComponent} from './container-management.component';
import {of, throwError} from 'rxjs';
import {ApiClientService} from '../../core/services/api-client.service';
import {RegistryInventoryComponent} from './registry-inventory.component';

describe('Read-only registry inventory', () => {
  const profile = {id: 4, kind: 'GHCR', name: 'Team', status: 'ACTIVE', method: 'BASIC'};
  function setup() {
    const api = {get: jasmine.createSpy(), post: jasmine.createSpy()};
    api.get.and.callFake((url: string) => of({success: true, data: url.endsWith('/registries') ? [profile] : []}));
    TestBed.configureTestingModule({providers: [{provide: ApiClientService, useValue: api}]});
    const fixture = TestBed.createComponent(RegistryInventoryComponent);
    fixture.detectChanges();
    return {api, fixture, view: fixture.componentInstance};
  }

  it('keeps Engine inventory available when the registry request fails', () => {
    const api = {get: (url: string) => {
      if (url === '/containers/registries') return throwError(() => ({status: 503}));
      const data = url === '/containers/engines' ? [{id: 9, name:'Local',status:'ACTIVE'}]
        : url.includes('/inventory/images') ? {content:[{id:8, dockerImageId:'local-image'}]} : [];
      return of({success:true, data});
    }};
    TestBed.configureTestingModule({providers:[provideRouter([]), {provide: ApiClientService, useValue: api},
      {provide: AuthStateService, useValue: {getRoles: () => ['ADMIN']}}]});
    const fixture = TestBed.createComponent(ContainerManagementComponent);
    fixture.detectChanges();
    expect(fixture.componentInstance.engines[0].id).toBe(9);
    expect(fixture.componentInstance.persistedImages[0].id).toBe(8);
    expect(fixture.nativeElement.textContent).toContain('Registry request failed');
  });

  it('registers with provider identity and clears write-only fields', () => {
    const {api, view, fixture} = setup();
    expect(fixture.nativeElement.textContent).toContain('No observations');
    view.provider = view.providers[2];
    view.endpoint = view.provider.endpoint;
    view.method = 'BASIC';
    view.username = 'reader';
    view.name = 'Team';
    const password = document.createElement('input');
    password.value = 'fixture';
    api.post.and.returnValue(of({success: true, data: profile}));
    view.register(password);
    expect(password.value).toBe('');
    expect(api.post).toHaveBeenCalledWith('/containers/registries', jasmine.objectContaining({kind:'GHCR', endpoint:'https://ghcr.io'}));
    password.value = 'replacement';
    view.manage('rotate', password);
    expect(password.value).toBe('');
    const count = api.post.calls.count();
    spyOn(window, 'confirm').and.returnValue(false);
    view.manage('revoke');
    expect(api.post.calls.count()).toBe(count);
  });

  it('shows partial scans and retry guidance without implying completion', () => {
    const {api, view, fixture} = setup();
    api.post.and.returnValue(of({success: true, data: {operation:'CATALOG', status:'PARTIAL', retrySeconds:30}}));
    view.run('CATALOG');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('PARTIAL');
    expect(fixture.nativeElement.textContent).toContain('Retry after 30');
    view.show('REPOSITORIES', 1);
    expect(api.get.calls.mostRecent().args[0]).toContain('page=1');
    api.post.and.returnValue(throwError(() => ({status:403})));
    view.run('PROBE');
    expect(view.error).toContain('Permission denied');
  });

  it('renders child platforms and verification evidence separately', () => {
    const {api, view, fixture} = setup();
    view.open({id: 2, path:'team/app', visibility:'UNKNOWN', access:'UNKNOWN', refreshed:null});
    api.get.and.returnValue(of({success:true, data:[{manifest:{digest:'index', layers:[],
      children:[{os:'linux', architecture:'arm64', digest:'child'}]}}]}));
    view.show('MANIFESTS');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('linux/arm64');
    api.post.and.returnValue(of({success:true, data:{operation:'RECONCILE', status:'SUCCEEDED'}}));
    api.get.and.callFake((url: string) => of({success:true, data: url.endsWith('/registries') ? [profile] :
      [{digest:'index', evidence:{status:'AMBIGUOUS',verifiedAttempts:[]}}]}));
    view.localId = 8;
    view.run('RECONCILE', 'index');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('AMBIGUOUS');
    expect(fixture.nativeElement.textContent).toContain('Verified CI attempts None');
  });
});
