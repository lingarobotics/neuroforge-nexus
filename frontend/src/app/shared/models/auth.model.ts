import {
  AppRole,
  CredentialStatus,
  EmailDeliveryStatus,
  EmailType,
  EmploymentStatus
} from './role.model';

export interface UserProfile {
  userId: string;
  keycloakSubject: string;
  name: string;
  email: string;
  role: AppRole;
  employmentStatus: EmploymentStatus;
  createdAt: string;
  updatedAt: string;
}

export interface SessionContext {
  userId: string;
  keycloakSubject: string;
  name: string;
  email: string;
  roles: AppRole[];
  activeRole: AppRole;
  selectedRoleMatch: boolean;
  employmentStatus: EmploymentStatus;
}

export interface ProvisionEmployeeRequest {
  name: string;
  email: string;
  role: AppRole;
  emailOwnershipVerified: boolean;
}

export interface EmployeeDto {
  userId: string;
  keycloakSubject?: string;
  name: string;
  email: string;
  role: AppRole;
  employmentStatus: EmploymentStatus;
  credentialStatus: CredentialStatus;
  noticePeriodStartedAt?: string | null;
  noticeStartDate?: string | null;
  expectedLastWorkingDate?: string | null;
  noticePeriodReason?: string | null;
  terminatedAt?: string | null;
  terminationEffectiveDate?: string | null;
  terminationReason?: string | null;
  keycloakDeactivationStatus?: string | null;
  lastEmailDeliveryStatus?: EmailDeliveryStatus | null;
  lastEmailFailureReason?: string | null;
  lastEmailAttemptAt?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface EmployeeSummaryDto {
  userId: string;
  name: string;
  email: string;
  role: AppRole;
  employmentStatus: EmploymentStatus;
}

export interface NoticePeriodRequest {
  reason: string;
}

export interface ResignationRequestDto {
  id: number;
  employeeUserId: string;
  employeeName: string;
  reason: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  requestedAt: string;
  reviewerUserId?: string | null;
  reviewedAt?: string | null;
}

export interface AdminTransferRequestDto {
  recipientEmail: string;
  status: 'PENDING' | 'COMPLETED' | 'EXPIRED';
  expiresAt: string;
}

export interface TerminateEmployeeRequest {
  reason: string;
  effectiveDate?: string | null;
}

export interface ChangeRoleRequest {
  role: AppRole;
  reason: string;
}

export interface ForgotPasswordRequest {
  email: string;
}

export interface EmailDeliveryDto {
  id: number;
  emailType: EmailType;
  deliveryStatus: EmailDeliveryStatus;
  attempts: number;
  lastAttemptAt?: string | null;
  sentAt?: string | null;
  providerMessageId?: string | null;
  failureReason?: string | null;
}

export interface CredentialDeliveryResponse {
  employee: EmployeeDto;
  delivery: EmailDeliveryDto;
}

export interface CreateProjectRequest {
  name: string;
  description?: string;
  ownerUserId?: string;
}

export interface UpdateProjectRequest {
  name?: string;
  description?: string;
  status?: 'ACTIVE' | 'ARCHIVED';
  ownerUserId?: string;
}

export interface ProjectDto {
  id: number;
  name: string;
  description?: string;
  status: 'ACTIVE' | 'ARCHIVED';
  ownerId: string;
  ownerName?: string;
  createdAt: string;
  updatedAt: string;
}

export interface AssignMemberRequest {
  userId: string;
}

export interface ProjectMemberDto {
  userId: string;
  name: string;
  email: string;
  role: AppRole;
  assignedAt: string;
  endedAt?: string;
  assignmentStatus: 'ACTIVE' | 'ENDED';
}
