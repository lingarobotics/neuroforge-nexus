# Milestone One: Identity, Access and Employee Management

**Project:** NeuroForge Nexus  
**Milestone:** One  
**Status:** Core workflows locally verified by the developer; three workflows remain untested  
**Technology:** Angular 20, Java 25, Spring Boot, PostgreSQL 16, Keycloak 26.0.7

## 1. Purpose

Milestone One establishes the identity, authentication, authorization and employee-management foundation for NeuroForge Nexus. It provides the account and access-control capabilities on which later project-delivery modules depend.

The milestone includes:

- Keycloak-backed authentication using OpenID Connect Authorization Code Flow with PKCE.
- Backend JWT validation and application-user resolution.
- Initial administrator bootstrap and controlled administrator transfer.
- Administrator-managed employee provisioning and credential setup.
- Application roles and employment-status management.
- Employee profile and role-aware dashboards.
- Resignation, notice-period and termination workflows.
- Project creation and employee project membership.
- Application email notifications and delivery-recovery mechanisms.

## 2. Documentation map

| Document | Responsibility |
|---|---|
| [ARCHITECTURE.md](./ARCHITECTURE.md) | Application components, trust boundaries, integrations and principal data flows |
| [SYSTEM_DESIGN_DECISIONS.md](./SYSTEM_DESIGN_DECISIONS.md) | Security invariants, lifecycle rules and important implementation decisions |
| [FUNCTIONAL_WORKFLOWS.md](./FUNCTIONAL_WORKFLOWS.md) | Actor-based workflows, permissions, endpoints and state transitions |
| [NOTIFICATIONS.md](./NOTIFICATIONS.md) | Notification events, delivery mechanisms, recipients and recovery |
| [VERIFICATION.md](./VERIFICATION.md) | Developer-confirmed local runtime checks, source/test evidence and outstanding verification |
| [../../debugging/MILESTONE_ONE_DEBUGGING.md](../../debugging/MILESTONE_ONE_DEBUGGING.md) | Historical troubleshooting and development narrative |

## 3. Technology overview

| Layer | Technology | Responsibility |
|---|---|---|
| Frontend | Angular 20 | User interface, navigation and authenticated API requests |
| Backend | Java 25, Spring Boot | Business rules, API authorization, workflows and integrations |
| Identity provider | Keycloak 26.0.7 | Authentication, identity lifecycle and hosted credential actions |
| Application database | PostgreSQL 16 | Application users, roles, employment state, projects, memberships, audit and workflow records |
| Email delivery | Brevo | Delivery of Keycloak action emails and application lifecycle notifications |
| Scheduled termination integration | Azure timer/function components | Invokes the secured backend termination workflow |

## 4. Identity and access model

Keycloak is responsible for authenticating the person and issuing tokens. The Spring Boot backend validates incoming JWTs and resolves the authenticated identity to the application user stored in PostgreSQL.

PostgreSQL is the source of truth for application roles and employment status. The frontend, requested login role and untrusted token role claims do not determine application authorization.

Application roles:

- `ADMIN`
- `DEVELOPER`
- `PROJECT_MANAGER`
- `TESTER`
- `DEVOPS_ENGINEER`

Employment statuses:

- `ACTIVE`
- `IN_NOTICE_PERIOD`
- `TERMINATED`

`IN_NOTICE_PERIOD` employees retain application access until termination. `TERMINATED` employees are denied access to protected application operations.

## 5. Important workflow boundaries

- There is no public employee self-registration.
- Employee accounts are provisioned by an administrator.
- `/register-admin` is a protected administrator-transfer acceptance flow, not an open administrator signup page.
- Administrator transfer is separate from ordinary employee role editing.
- An administrator must transfer administrator responsibility before being terminated.
- Passwords are handled by Keycloak-hosted credential flows. The Angular application and Spring Boot backend do not receive or relay plaintext passwords.
- Employee email ownership is verified by the administrator before provisioning. The employee is not required to complete Keycloak `VERIFY_EMAIL` as part of this workflow.
- A forced first-login password change is not part of the intended employee provisioning workflow.

## 6. Runtime verification summary

The developer exercised the following workflows in the local environment and confirmed that they worked as expected:

- Keycloak login through the NeuroForge Nexus login page.
- Backend JWT acceptance and resolution of the correct PostgreSQL user and application role.
- Initial administrator bootstrap, password setup and login.
- Administrator transfer from one email identity to another.
- Employee provisioning, password setup and credential reissue.
- Employee directory, profile and dashboard access.
- Application role changes and role restrictions.
- Resignation submission, approval, rejection and rejection cooldown.
- Notice-period calculation.
- Immediate and scheduled termination.
- Terminated-user access restrictions.
- Project lifecycle, membership and project access restrictions.
- Ending active project memberships when an employee is terminated.
- Application email notifications and email-delivery recovery.

The following were **not tested** locally:

1. Forgot-password email delivery and password reset.
2. Administrator retry of Keycloak account deactivation.
3. Azure termination timer integration.

These are untested workflows, not confirmed failures. See [VERIFICATION.md](./VERIFICATION.md) for the evidence categories and detailed checklist.

## 7. Scope boundary

This documentation describes Milestone One. It does not imply production deployment acceptance or verification of external services and scheduled infrastructure that were not exercised locally. In particular, successful local scheduled termination does not by itself establish that the Azure timer trigger has been deployed and verified.

## 8. Maintenance rule

Keep each topic authoritative in one document. The README should remain an overview; architecture belongs in `ARCHITECTURE.md`; rationale and invariants belong in `SYSTEM_DESIGN_DECISIONS.md`; step-by-step behavior belongs in `FUNCTIONAL_WORKFLOWS.md`; notification behavior belongs in `NOTIFICATIONS.md`; and evidence belongs in `VERIFICATION.md`.

When implementation behavior changes, update the relevant authoritative document rather than copying the same explanation into several files.

---

## Author
Ramalingam Jayavelu
Java Virtual Intern, Infosys Springboard
