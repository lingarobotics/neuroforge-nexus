import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { ApiClientService } from '../../../core/services/api-client.service';
import { EmployeeDto, ProvisionEmployeeRequest } from '../../../shared/models/auth.model';
import { AppRole, EmploymentStatus, ROLE_OPTIONS } from '../../../shared/models/role.model';

@Component({
  selector: 'app-employee-management',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './employee-management.component.html',
  styleUrl: './employee-management.component.css'
})
export class EmployeeManagementComponent implements OnInit {
  readonly authState = inject(AuthStateService);
  private readonly api = inject(ApiClientService);
  readonly roleOptions = ROLE_OPTIONS;
  readonly employees: EmployeeDto[] = [];
  name = '';
  email = '';
  role: AppRole = 'DEVELOPER';
  isLoading = false;
  errorMessage = '';
  successMessage = '';

  get userRoles(): string[] {
    return this.authState.getRoles();
  }

  canProvision(): boolean {
    return this.userRoles.includes('ADMIN');
  }

  ngOnInit(): void {
    this.loadEmployees();
  }

  loadEmployees(): void {
    this.isLoading = true;
    this.api.get<EmployeeDto[]>('/employees').subscribe({
      next: (response) => {
        this.employees.splice(0, this.employees.length, ...(response.data ?? []));
        this.isLoading = false;
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to load employees.';
        this.isLoading = false;
      }
    });
  }

  provisionEmployee(): void {
    const request: ProvisionEmployeeRequest = {
      name: this.name.trim(),
      email: this.email.trim(),
      role: this.role
    };
    this.errorMessage = '';
    this.successMessage = '';
    this.isLoading = true;
    this.api.post<EmployeeDto>('/employees', request).subscribe({
      next: (response) => {
        if (response.data) {
          this.employees.push(response.data);
          this.name = '';
          this.email = '';
          this.successMessage = 'Employee identity and application access were provisioned.';
        }
        this.isLoading = false;
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to provision employee.';
        this.isLoading = false;
      }
    });
  }

  nextStatus(status: EmploymentStatus): EmploymentStatus | null {
    if (status === 'ACTIVE') return 'IN_NOTICE_PERIOD';
    if (status === 'IN_NOTICE_PERIOD') return 'NOT_EMPLOYED';
    return null;
  }

  changeStatus(employee: EmployeeDto): void {
    const status = this.nextStatus(employee.employmentStatus);
    if (!status) return;
    this.api.patch<EmployeeDto>(
      `/employees/${encodeURIComponent(employee.userId)}/employment-status`,
      { employmentStatus: status }
    ).subscribe({
      next: (response) => {
        if (response.data) {
          const index = this.employees.findIndex((entry) => entry.userId === employee.userId);
          if (index >= 0) this.employees[index] = response.data;
          this.successMessage = `Employment status changed to ${status}.`;
        }
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to update employment status.';
      }
    });
  }
}