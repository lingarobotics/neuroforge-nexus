import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { ApiClientService } from '../../../core/services/api-client.service';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { ResignationRequestComponent } from './resignation-request.component';

describe('ResignationRequestComponent', () => {
  let fixture: ComponentFixture<ResignationRequestComponent>;
  let component: ResignationRequestComponent;
  let api: jasmine.SpyObj<ApiClientService>;
  let authState: jasmine.SpyObj<AuthStateService>;

  beforeEach(async () => {
    api = jasmine.createSpyObj<ApiClientService>('ApiClientService', ['get', 'post']);
    authState = jasmine.createSpyObj<AuthStateService>('AuthStateService', ['getRoles']);
    authState.getRoles.and.returnValue(['DEVELOPER']);
    api.get.and.returnValue(of({
      success: true,
      message: 'Requests',
      data: [],
      timestamp: '',
      requestId: ''
    }));
    await TestBed.configureTestingModule({
      imports: [ResignationRequestComponent],
      providers: [
        { provide: ApiClientService, useValue: api },
        { provide: AuthStateService, useValue: authState }
      ]
    }).compileComponents();
    fixture = TestBed.createComponent(ResignationRequestComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('submits a resignation request for administrator review', () => {
    api.post.and.returnValue(of({
      success: true,
      message: 'Submitted',
      data: {
        id: 11,
        employeeUserId: 'DEVELOPER-00001',
        employeeName: 'Asha',
        reason: 'Moving on',
        status: 'PENDING',
        requestedAt: '2026-12-01T10:00:00'
      },
      timestamp: '',
      requestId: ''
    }));
    component.reason = ' Moving on ';

    component.submit();

    expect(api.post).toHaveBeenCalledWith('/employees/me/resignation-requests', { reason: 'Moving on' });
    expect(component.successMessage).toContain('submitted');
    expect(component.requests[0].status).toBe('PENDING');
  });

  it('does not allow administrator accounts to submit resignation requests', () => {
    authState.getRoles.and.returnValue(['ADMIN']);

    expect(component.canSubmit).toBeFalse();
    component.reason = 'Moving on';
    component.submit();

    expect(api.post).not.toHaveBeenCalled();
  });
});
