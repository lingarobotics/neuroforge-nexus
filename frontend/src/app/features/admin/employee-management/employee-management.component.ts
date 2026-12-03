import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthStateService } from '../../../core/auth/auth-state.service';
import { ApiClientService } from '../../../core/services/api-client.service';
import {
  CredentialDeliveryResponse,
  AdminTransferRequestDto,
  EmployeeDto,
  ProvisionEmployeeRequest,
  ResignationRequestDto
} from '../../../shared/models/auth.model';
import { AppRole, ROLE_OPTIONS } from '../../../shared/models/role.model';

type ActiveAction = 'SEND_CREDENTIALS' | 'REISSUE_CREDENTIALS' | 'CHANGE_ROLE' | 'TERMINATE' | null;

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
  readonly roleOptions = ROLE_OPTIONS.filter((option) => option.value !== 'ADMIN');
  readonly employees: EmployeeDto[] = [];
  readonly pendingResignations: ResignationRequestDto[] = [];

  name = '';
  email = '';
  role: AppRole = 'DEVELOPER';
  isLoading = false;
  isSubmittingAction = false;
  errorMessage = '';
  successMessage = '';

  selectedEmployee: EmployeeDto | null = null;
  activeAction: ActiveAction = null;

  newRole: AppRole = 'DEVELOPER';
  roleChangeReason = '';
  terminationReason = '';
  terminationEffectiveDate = '';
  terminationConfirmed = false;
  emailOwnershipVerified = false;
  rejectionRequest: ResignationRequestDto | null = null;
  rejectionReason = '';
  transferEmail = '';
  transferDialogOpen = false;

  get userRoles(): string[] {
    return this.authState.getRoles();
  }

  get currentUserId(): string | null {
    return this.authState.getSession()?.userId ?? null;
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
    this.api.get<ResignationRequestDto[]>('/employees/resignation-requests/pending').subscribe({
      next: (response) => {
        this.pendingResignations.splice(0, this.pendingResignations.length, ...(response.data ?? []));
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to load resignation requests.';
      }
    });
  }

  approveResignation(request: ResignationRequestDto): void {
    this.clearMessages();
    this.isSubmittingAction = true;
    this.api.post<ResignationRequestDto>(
      `/employees/${encodeURIComponent(request.employeeUserId)}/resignation-requests/${request.id}/approve`,
      {}
    ).subscribe({
      next: (response) => {
        this.pendingResignations.splice(
          this.pendingResignations.findIndex((entry) => entry.id === request.id), 1);
        if (response.data) {
          this.successMessage = `${request.employeeUserId} moved to IN_NOTICE_PERIOD.`;
        }
        this.loadEmployees();
        this.isSubmittingAction = false;
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to approve resignation request.';
        this.isSubmittingAction = false;
      }
    });
  }

  openRejectResignation(request: ResignationRequestDto): void {
    this.clearMessages();
    this.rejectionRequest = request;
    this.rejectionReason = '';
  }

  closeRejectResignation(): void {
    this.rejectionRequest = null;
    this.rejectionReason = '';
    this.isSubmittingAction = false;
  }

  rejectResignation(): void {
    if (!this.rejectionRequest || !this.rejectionReason.trim() || this.isSubmittingAction) return;
    const request = this.rejectionRequest;
    this.clearMessages();
    this.isSubmittingAction = true;
    this.api.post<ResignationRequestDto>(
      `/employees/${encodeURIComponent(request.employeeUserId)}/resignation-requests/${request.id}/reject`,
      { reason: this.rejectionReason.trim() }
    ).subscribe({
      next: () => {
        this.pendingResignations.splice(
          this.pendingResignations.findIndex((entry) => entry.id === request.id), 1);
        this.successMessage = `${request.employeeUserId}'s request was denied. A three-month cooldown applies.`;
        this.closeRejectResignation();
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to deny resignation request.';
        this.isSubmittingAction = false;
      }
    });
  }

  openTransferAdmin(): void {
    this.clearMessages();
    this.transferEmail = '';
    this.transferDialogOpen = true;
  }

  closeTransferAdmin(): void {
    this.transferDialogOpen = false;
    this.transferEmail = '';
    this.isSubmittingAction = false;
  }

  requestAdminTransfer(): void {
    const email = this.transferEmail.trim();
    if (!email || this.isSubmittingAction) return;
    this.clearMessages();
    this.isSubmittingAction = true;
    this.api.post<AdminTransferRequestDto>('/admin/transfers', { email }).subscribe({
      next: (response) => {
        this.successMessage = response.data
          ? `Invitation queued for ${response.data.recipientEmail}. Your administrator access remains unchanged until registration is completed.`
          : 'Administrator transfer invitation queued. Your access remains unchanged until registration is completed.';
        this.closeTransferAdmin();
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to start administrator access transfer.';
        this.isSubmittingAction = false;
      }
    });
  }

  provisionEmployee(): void {
    if (!this.emailOwnershipVerified) {
      this.errorMessage = 'Verify email ownership before provisioning the employee.';
      return;
    }
    const request: ProvisionEmployeeRequest = {
      name: this.name.trim(),
      email: this.email.trim(),
      role: this.role,
      emailOwnershipVerified: this.emailOwnershipVerified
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
          this.emailOwnershipVerified = false;
          this.successMessage =
            `Employee ${response.data.userId} provisioned. Review and approve credential delivery when ready.`;
        }
        this.isLoading = false;
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to provision employee.';
        this.isLoading = false;
      }
    });
  }

  openSendCredentials(employee: EmployeeDto): void {
    this.clearMessages();
    this.selectedEmployee = employee;
    this.activeAction = 'SEND_CREDENTIALS';
  }

  openReissueCredentials(employee: EmployeeDto): void {
    this.clearMessages();
    this.selectedEmployee = employee;
    this.activeAction = 'REISSUE_CREDENTIALS';
  }

  openChangeRole(employee: EmployeeDto): void {
    this.clearMessages();
    this.selectedEmployee = employee;
    this.newRole = employee.role;
    this.roleChangeReason = '';
    this.activeAction = 'CHANGE_ROLE';
  }

  openTerminate(employee: EmployeeDto): void {
    this.clearMessages();
    this.selectedEmployee = employee;
    this.terminationReason = '';
    this.terminationEffectiveDate = new Date().toISOString().slice(0, 10);
    this.terminationConfirmed = false;
    this.activeAction = 'TERMINATE';
  }

  closeModal(): void {
    this.selectedEmployee = null;
    this.activeAction = null;
    this.isSubmittingAction = false;
  }

  confirmSendCredentials(): void {
    if (!this.selectedEmployee) return;
    const endpoint = this.activeAction === 'REISSUE_CREDENTIALS'
      ? `/employees/${encodeURIComponent(this.selectedEmployee.userId)}/reissue-credentials`
      : `/employees/${encodeURIComponent(this.selectedEmployee.userId)}/send-credentials`;
    this.submitCredentialDelivery(endpoint);
  }

  retryCredentialDelivery(employee: EmployeeDto): void {
    this.clearMessages();
    this.isSubmittingAction = true;
    this.api.post<CredentialDeliveryResponse>(
      `/employees/${encodeURIComponent(employee.userId)}/retry-credentials`,
      {}
    ).subscribe({
      next: (response) => {
        this.handleDeliveryResponse(response.data);
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to retry credential email delivery.';
        this.isSubmittingAction = false;
      }
    });
  }

  confirmChangeRole(): void {
    if (!this.selectedEmployee || !this.roleChangeReason.trim()) {
      this.errorMessage = 'Please provide a reason for the role change.';
      return;
    }
    this.clearMessages();
    this.isSubmittingAction = true;
    this.api.patch<EmployeeDto>(
      `/employees/${encodeURIComponent(this.selectedEmployee.userId)}/role`,
      { role: this.newRole, reason: this.roleChangeReason.trim() }
    ).subscribe({
      next: (response) => {
        if (response.data) {
          this.replaceEmployee(response.data);
          this.successMessage = `Updated role for ${response.data.userId} to ${response.data.role}.`;
        }
        this.closeModal();
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to update employee role.';
        this.isSubmittingAction = false;
      }
    });
  }

  confirmTerminate(): void {
    if (!this.selectedEmployee || !this.terminationReason.trim() || !this.terminationConfirmed) {
      this.errorMessage = 'Please provide a termination reason and confirm the action.';
      return;
    }
    this.clearMessages();
    this.isSubmittingAction = true;
    this.api.post<EmployeeDto>(
      `/employees/${encodeURIComponent(this.selectedEmployee.userId)}/terminate`,
      {
        reason: this.terminationReason.trim(),
        effectiveDate: this.terminationEffectiveDate || null
      }
    ).subscribe({
      next: (response) => {
        if (response.data) {
          this.replaceEmployee(response.data);
          if (response.data.keycloakDeactivationStatus === 'COMPLETED') {
            this.successMessage = `Employee ${response.data.userId} terminated and Keycloak sessions revoked.`;
          } else {
            this.errorMessage =
              `Employee ${response.data.userId} terminated in PostgreSQL (API access denied), ` +
              `but Keycloak deactivation is ${response.data.keycloakDeactivationStatus ?? 'PENDING'}. Use Retry Deactivation.`;
          }
        }
        this.closeModal();
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to terminate employee.';
        this.isSubmittingAction = false;
      }
    });
  }

  retryKeycloakDeactivation(employee: EmployeeDto): void {
    this.clearMessages();
    this.api.post<void>(
      `/employees/${encodeURIComponent(employee.userId)}/retry-deactivation`,
      {}
    ).subscribe({
      next: () => {
        this.successMessage = `Keycloak deactivation retry queued for ${employee.userId}.`;
        this.loadEmployees();
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to queue Keycloak deactivation retry.';
      }
    });
  }

  canSendCredentials(employee: EmployeeDto): boolean {
    return employee.employmentStatus !== 'TERMINATED'
      && employee.credentialStatus === 'PENDING_APPROVAL';
  }

  canReissueCredentials(employee: EmployeeDto): boolean {
    return employee.employmentStatus !== 'TERMINATED'
      && employee.credentialStatus === 'DELIVERED';
  }

  canRetryCredentials(employee: EmployeeDto): boolean {
    return employee.employmentStatus !== 'TERMINATED'
      && employee.credentialStatus === 'FAILED';
  }

  canRetryDeactivation(employee: EmployeeDto): boolean {
    return employee.employmentStatus === 'TERMINATED'
      && (employee.keycloakDeactivationStatus === 'FAILED' || employee.keycloakDeactivationStatus === 'PENDING');
  }

  private submitCredentialDelivery(endpoint: string): void {
    this.clearMessages();
    this.isSubmittingAction = true;
    this.api.post<CredentialDeliveryResponse>(endpoint, {}).subscribe({
      next: (response) => {
        this.handleDeliveryResponse(response.data);
        this.closeModal();
      },
      error: (error: { error?: { message?: string } }) => {
        this.errorMessage = error.error?.message ?? 'Unable to send password setup email.';
        this.isSubmittingAction = false;
      }
    });
  }

  private handleDeliveryResponse(data: CredentialDeliveryResponse | null): void {
    this.isSubmittingAction = false;
    if (!data) return;
    this.replaceEmployee(data.employee);
    if (data.delivery.deliveryStatus === 'ACCEPTED') {
      this.successMessage = `Keycloak accepted the password setup email for ${data.employee.email}.`;
    } else {
      this.errorMessage = `Password setup email failed: ${data.delivery.failureReason ?? 'Keycloak provider error'}`;
    }
  }

  private replaceEmployee(updated: EmployeeDto): void {
    const index = this.employees.findIndex((entry) => entry.userId === updated.userId);
    if (index >= 0) {
      this.employees[index] = updated;
    }
  }

  private clearMessages(): void {
    this.errorMessage = '';
    this.successMessage = '';
  }
}
