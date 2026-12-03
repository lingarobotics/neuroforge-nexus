export const APP_ROLES = [
  'ADMIN',
  'PROJECT_MANAGER',
  'DEVELOPER',
  'TESTER',
  'DEVOPS_ENGINEER'
] as const;

export type AppRole = (typeof APP_ROLES)[number];

export const EMPLOYMENT_STATUSES = [
  'ACTIVE',
  'IN_NOTICE_PERIOD',
  'TERMINATED'
] as const;

export type EmploymentStatus = (typeof EMPLOYMENT_STATUSES)[number];

export const PROJECT_STATUSES = [
  'ACTIVE',
  'ARCHIVED'
] as const;

export type ProjectStatus = (typeof PROJECT_STATUSES)[number];

export const MEMBERSHIP_STATUSES = [
  'ACTIVE',
  'ENDED'
] as const;

export type MembershipStatus = (typeof MEMBERSHIP_STATUSES)[number];

export type CredentialStatus = 'PENDING_APPROVAL' | 'DELIVERED' | 'FAILED' | 'ACTIVE';

export type EmailDeliveryStatus = 'PENDING' | 'PROCESSING' | 'ACCEPTED' | 'DELIVERED' | 'BOUNCED' | 'FAILED';

export type EmailType =
  | 'CREDENTIAL_DELIVERY'
  | 'CREDENTIAL_REISSUE'
  | 'PASSWORD_RESET'
  | 'EMPLOYMENT_NOTICE_NOTIFICATION'
  | 'EMPLOYMENT_TERMINATION_NOTIFICATION'
  | 'ROLE_CHANGE_NOTIFICATION'
  | 'ADMIN_TRANSFER_INVITATION'
  | 'ADMIN_ACCESS_TRANSFERRED';

export interface RoleOption {
  value: AppRole;
  label: string;
}

export const ROLE_OPTIONS: RoleOption[] = [
  { value: 'ADMIN', label: 'Admin' },
  { value: 'PROJECT_MANAGER', label: 'Project Manager' },
  { value: 'DEVELOPER', label: 'Developer' },
  { value: 'TESTER', label: 'Tester' },
  { value: 'DEVOPS_ENGINEER', label: 'DevOps Engineer' }
];