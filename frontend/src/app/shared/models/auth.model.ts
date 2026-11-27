import { AppRole, EmploymentStatus } from './role.model';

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

export interface LoginRequest {
  loginId: string;
  requestedRole: AppRole;
}

export interface AdminRegistrationRequest {
  email: string;
}

export interface AdminRegistrationCompleteRequest {
  email: string;
  verificationToken: string;
}

export interface ProvisionEmployeeRequest {
  name: string;
  email: string;
  role: AppRole;
}

export interface EmployeeDto {
  userId: string;
  name: string;
  email: string;
  role: AppRole;
  employmentStatus: EmploymentStatus;
  createdAt: string;
  updatedAt: string;
}

export interface ChangeEmploymentStatusRequest {
  employmentStatus: EmploymentStatus;
}

export interface CreateProjectRequest {
  name: string;
  description?: string;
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