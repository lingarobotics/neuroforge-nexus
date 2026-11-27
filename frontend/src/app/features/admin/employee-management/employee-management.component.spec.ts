import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { ApiClientService } from '../../../core/services/api-client.service';
import { EmployeeDto } from '../../../shared/models/auth.model';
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

    component.provisionEmployee();

    expect(api.post).toHaveBeenCalledWith('/employees', {
      name: 'New Developer',
      email: 'new@example.com',
      role: 'DEVELOPER'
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

    component.provisionEmployee();

    expect(component.errorMessage).toBe('An identity with this email already exists in Keycloak');
    expect(component.isLoading).toBeFalse();
  });
});
