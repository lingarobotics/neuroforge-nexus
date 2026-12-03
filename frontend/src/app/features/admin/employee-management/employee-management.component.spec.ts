import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { ApiClientService } from '../../../core/services/api-client.service';
import { EmployeeDto, ResignationRequestDto } from '../../../shared/models/auth.model';
import { EmployeeManagementComponent } from './employee-management.component';

describe('EmployeeManagementComponent', () => {
  let fixture: ComponentFixture<EmployeeManagementComponent>;
  let component: EmployeeManagementComponent;
  let api: jasmine.SpyObj<ApiClientService>;
  let authState: jasmine.SpyObj<AuthStateService>;

  const employee: EmployeeDto = {
    userId: 'DEVELOPER-00001',
    name: 'New Developer',
    email: 'new@example.com',
    role: 'DEVELOPER',
    employmentStatus: 'ACTIVE',
    credentialStatus: 'PENDING_APPROVAL',
    createdAt: '2026-11-27T00:00:00',
    updatedAt: '2026-11-27T00:00:00'
  };

  beforeEach(async () => {
    api = jasmine.createSpyObj<ApiClientService>('ApiClientService', ['get', 'post']);
    authState = jasmine.createSpyObj<AuthStateService>('AuthStateService', ['getRoles']);
    api.get.and.returnValue(of({
      success: true,
      message: 'Employees',
      data: [],
      timestamp: '',
      requestId: ''
    }));
    authState.getRoles.and.returnValue(['ADMIN']);

    await TestBed.configureTestingModule({
      imports: [EmployeeManagementComponent],
      providers: [
        { provide: ApiClientService, useValue: api },
        { provide: AuthStateService, useValue: authState }
      ]
    }).compileComponents();

    fixture = TestBed.createComponent(EmployeeManagementComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('submits the employee request and appends the returned employee', () => {
    api.post.and.returnValue(of({
      success: true,
      message: 'Employee provisioned',
      data: employee,
      timestamp: '',
      requestId: ''
    }));
    component.name = ' New Developer ';
    component.email = ' new@example.com ';
    component.role = 'DEVELOPER';
    component.emailOwnershipVerified = true;

    component.provisionEmployee();

    expect(api.post).toHaveBeenCalledWith('/employees', {
      name: 'New Developer',
      email: 'new@example.com',
      role: 'DEVELOPER',
      emailOwnershipVerified: true
    });
    expect(component.employees).toEqual([employee]);
    expect(component.successMessage).toContain('provisioned');
  });

  it('shows the API conflict message when provisioning fails', () => {
    api.post.and.returnValue(throwError(() => ({
      error: { message: 'An identity with this email already exists in Keycloak' }
    })));
    component.name = 'New Developer';
    component.email = 'new@example.com';
    component.emailOwnershipVerified = true;

    component.provisionEmployee();

    expect(component.errorMessage).toBe('An identity with this email already exists in Keycloak');
    expect(component.isLoading).toBeFalse();
  });

  it('does not provision an employee before the admin confirms email ownership', () => {
    component.name = 'New Developer';
    component.email = 'new@example.com';

    component.provisionEmployee();

    expect(api.post).not.toHaveBeenCalledWith('/employees', jasmine.anything());
    expect(component.errorMessage).toContain('Verify email ownership');
  });

  it('sends an internal reason when an administrator denies a resignation request', () => {
    const request: ResignationRequestDto = {
      id: 21,
      employeeUserId: 'DEVELOPER-00002',
      employeeName: 'Asha',
      reason: 'Moving on',
      status: 'PENDING',
      requestedAt: '2026-12-01T10:00:00'
    };
    api.post.and.returnValue(of({
      success: true,
      message: 'Denied',
      data: { ...request, status: 'REJECTED' },
      timestamp: '',
      requestId: ''
    }));
    component.pendingResignations.push(request);
    component.openRejectResignation(request);
    component.rejectionReason = 'Internal staffing review';

    component.rejectResignation();

    expect(api.post).toHaveBeenCalledWith(
      '/employees/DEVELOPER-00002/resignation-requests/21/reject',
      { reason: 'Internal staffing review' }
    );
    expect(component.pendingResignations).toEqual([]);
    expect(component.successMessage).toContain('three-month cooldown');
  });

  it('starts a separate administrator transfer without provisioning an employee', () => {
    api.post.and.returnValue(of({
      success: true,
      message: 'Invitation queued',
      data: {
        recipientEmail: 'new-admin@example.com',
        status: 'PENDING',
        expiresAt: '2026-12-03T10:00:00'
      },
      timestamp: '',
      requestId: ''
    }));
    component.openTransferAdmin();
    component.transferEmail = 'new-admin@example.com';

    component.requestAdminTransfer();

    expect(api.post).toHaveBeenCalledWith('/admin/transfers', { email: 'new-admin@example.com' });
    expect(component.successMessage).toContain('remains unchanged');
    expect(component.transferDialogOpen).toBeFalse();
  });

  it('renders the transfer admin modal in the DOM when Transfer Admin Access is clicked', () => {
    const fixture = TestBed.createComponent(EmployeeManagementComponent);
    fixture.detectChanges();

    const transferButton = Array.from(
      fixture.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>
    ).find((button) => button.textContent?.trim() === 'Transfer Admin Access');

    expect(transferButton).toBeTruthy();
    transferButton?.click();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('#transfer-admin-title')?.textContent?.trim())
      .toBe('Transfer Admin Access');
  });
});
