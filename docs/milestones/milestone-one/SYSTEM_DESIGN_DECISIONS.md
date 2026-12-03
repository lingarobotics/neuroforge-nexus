# Milestone One: System Design Decisions

This document records the principal security, identity and workflow decisions that constrain Milestone One. It describes intended system behavior and the reasons for preserving those boundaries.

## 1. Identity and authentication

### 1.1 Keycloak owns authentication

**Decision:** Use Keycloak as the identity provider and use OpenID Connect Authorization Code Flow with PKCE S256.

**Reason:** Credential collection, authentication and identity-level password actions remain within the identity provider. The application consumes a token rather than handling a user's password.

**Invariant:**
- Angular redirects to the Keycloak-hosted login page.
- The backend validates access tokens.
- Keycloak Direct Access Grants remain disabled.
- The application must not introduce a password-collection API that forwards plaintext credentials to Spring Boot.

### 1.2 Backend authorization uses PostgreSQL application state

**Decision:** PostgreSQL is authoritative for application roles and employment status.

**Reason:** Application permissions and employment lifecycle are business data. They must not be controlled by a browser-selected role or an untrusted client claim.

**Invariant:**
- The backend validates token signature, issuer and audience.
- The authenticated Keycloak subject is resolved to the application user.
- The backend loads role and employment status from PostgreSQL.
- The role requested during login is not authorization evidence.
- Frontend route guards and hidden controls do not replace backend authorization.

### 1.3 Keycloak identity and application user are separate records

**Decision:** Keep identity-provider responsibilities separate from application-user responsibilities.

**Reason:** A valid Keycloak identity does not, by itself, establish that the person has an authorized application account, the correct application role or an active employment relationship.

**Invariant:** Identity reconciliation must be explicit and safe. A matching email address alone must not silently authorize adoption of an existing identity when the required ownership/registration evidence is absent.

## 2. Account creation and administrator governance

### 2.1 No public employee self-registration

**Decision:** Employees are provisioned by an administrator.

**Reason:** NeuroForge Nexus is an organization-managed application. Account creation must be controlled by an authorized administrator.

**Invariant:**
- There is no public employee signup workflow.
- The administrator verifies email ownership before provisioning.
- Provisioned employees are not required to complete Keycloak `VERIFY_EMAIL`.
- Employee credentials are established through Keycloak-hosted actions.
- The application does not relay plaintext passwords.

### 2.2 Initial administrator bootstrap is controlled

**Decision:** Bootstrap the initial administrator through the configured bootstrap process rather than a public signup page.

**Relevant configuration:** `INITIAL_ADMIN_EMAIL` and `INITIAL_ADMIN_NAME`.

**Reason:** The first administrator establishes the initial governance authority and must not be claimable by an arbitrary visitor.

**Invariant:** Bootstrap ownership and registration evidence must be checked. Do not automatically adopt an existing Keycloak identity merely because its email matches the configured address if the required ownership marker is missing.

### 2.3 Administrator transfer is separate from employee role editing

**Decision:** Use a dedicated invitation-based administrator-transfer workflow.

**Reason:** Transferring organization-wide administrative responsibility is a governance operation, not an ordinary employee role update.

**Invariant:**
- Only an active administrator may initiate a transfer.
- The transfer invitation is time-limited (24 hours).
- The recipient must complete the protected registration/acceptance process and authenticate.
- The service validates the invitation, recipient identity and email.
- The recipient becomes `ADMIN`; the outgoing administrator becomes `DEVELOPER`.
- The transfer is coordinated and audited.
- The outgoing administrator must not terminate themselves while retaining administrator responsibility.
- The recipient need not already exist as an employee before receiving a valid transfer invitation.

`/register-admin` is the protected transfer-acceptance route. It is not public administrator registration.

## 3. Application roles

The application roles are:

- `ADMIN`
- `DEVELOPER`
- `PROJECT_MANAGER`
- `TESTER`
- `DEVOPS_ENGINEER`

**Decision:** Ordinary employee role editing cannot assign `ADMIN`.

**Reason:** Administrator authority is governed by the separate transfer process.

**Additional invariants:**
- Only an administrator can perform ordinary employee role changes.
- A terminated employee cannot be changed through the ordinary role-change workflow.
- The last active administrator cannot be demoted.
- Self-demotion is blocked where it would violate administrator governance.
- Authorization is enforced by the backend using PostgreSQL role data.

## 4. Employment lifecycle

### 4.1 Approved employment statuses

The approved statuses are:

| Status | Meaning |
|---|---|
| `ACTIVE` | Employee is active and has normal application access subject to role permissions |
| `IN_NOTICE_PERIOD` | Employee has an approved notice period and retains application access until termination |
| `TERMINATED` | Employment has ended and protected application access is denied |

Do not use `NOT_EMPLOYED` as an application status.

### 4.2 Notice-period duration and date calculation

**Decision:** The notice period is calculated in calendar days and controlled by environment configuration.

**Configuration:** `NOTICE_PERIOD_DAYS`, default `90`.

**Reason:** The duration must be configurable without changing application code, and the business rule explicitly uses calendar days rather than working days.

**Invariant:** Date calculations use the configured policy and `Asia/Kolkata` as the business time zone. Do not hardcode a 90-day duration in workflow logic.

### 4.3 Resignation approval and rejection

**Decision:** Resignation requests are reviewed by an administrator.

**Approval behavior:**
- Approval starts the employee's notice period.
- The review and resulting lifecycle event are recorded.
- The employee remains able to access the application during `IN_NOTICE_PERIOD`.

**Rejection behavior:**
- A rejection reason is mandatory.
- The employee remains `ACTIVE`.
- The internal rejection reason must not be exposed to the employee.
- A three-month cooldown applies before another resignation request can be submitted.

### 4.4 Termination and access revocation

**Decision:** Termination is terminal in the employment lifecycle.

**Invariant:**
- `ACTIVE` can transition to `TERMINATED` through authorized immediate termination.
- `IN_NOTICE_PERIOD` can transition to `TERMINATED` through an authorized administrator action or due-date processing.
- `TERMINATED` has no ordinary reactivation transition.
- A terminated employee is denied protected API access, including when presenting an otherwise unexpired JWT.
- An administrator cannot terminate themselves while retaining administrator responsibility.
- An administrator must transfer administrative responsibility before termination.
- Employee records are retained; termination is not a reason to delete the application user.

### 4.5 External identity deactivation is recoverable

**Decision:** Application termination and Keycloak account deactivation are coordinated through durable state and retry mechanisms rather than assumed to be one atomic transaction.

**Reason:** A database transaction cannot atomically commit an external Keycloak operation.

**Invariant:** The application records the termination and deactivation work. Failed external deactivation can be retried. A failure to disable the external identity must not silently restore application access to a `TERMINATED` user.

## 5. Project and membership rules

**Decision:** Project membership is independent from employment status and application role, but membership eligibility depends on active employment.

**Invariant:**
- Only active employees can be newly assigned to an active project.
- Project managers are restricted to projects they own for management operations.
- Administrators can manage projects across the organization.
- Employees can access projects for which they have active membership, subject to the backend rules.
- Removing a member ends the membership record rather than deleting its history.
- Terminating an employee ends their active project memberships.
- Changing an employee's application role does not automatically end project memberships.
- Reactivating an archived project does not automatically restore memberships that were previously ended.

## 6. Password and credential handling

**Decision:** Keycloak hosts password setup and reset pages.

**Reason:** Password material should remain inside the identity provider's credential flow.

**Invariant:**
- Spring Boot does not receive plaintext passwords.
- Employee provisioning triggers credential setup only through the explicit credential action.
- Credential reissue is an administrator-controlled operation.
- Employee provisioning does not require `VERIFY_EMAIL` because the administrator has already verified email ownership.
- Forced first-login password change is not required by the intended workflow.

## 7. Email delivery design

**Decision:** Keep Keycloak action emails and application lifecycle emails as separate delivery paths.

**Reason:** They have different producers, templates, triggering conditions and operational recovery paths.

**Invariant:**
- Keycloak-originated password actions use the configured Keycloak email-sender integration.
- Application lifecycle notifications are generated by Spring Boot and recorded in the application outbox.
- Delivery status is reconciled through delivery records and provider webhook events.
- Enqueueing an email is not the same as provider acceptance or recipient delivery.
- Retry behavior must be considered in light of the possibility that a provider accepted a message but the application failed to persist the response.
- Missing notification producers must be documented rather than implied by the existence of an email service.

## 8. Persistence and auditability

**Decision:** Persist business workflow state and audit events in PostgreSQL.

**Reason:** Identity, employment, resignation, transfer and project workflows need durable records and traceable state transitions.

**Invariant:**
- Preserve existing migrations and user data.
- Do not use destructive database resets as a routine troubleshooting step.
- Record sensitive governance transitions, including administrator transfer and employment review.
- Store invitation tokens as hashes rather than plaintext token values.
- Keep encrypted invitation URL material protected where required by the implementation.
- Keep internal rejection reasons internal and out of employee-facing DTOs and notifications.

## 9. Scheduled processing

**Decision:** The backend owns the notice-period policy and termination business rules; the Azure timer is an invocation mechanism.

**Reason:** Business behavior should not be duplicated in the scheduler.

**Invariant:** The timer invokes a secured internal backend operation. The backend determines which notice periods are due using the configured policy and business time zone. Local verification of scheduled termination does not establish that the Azure timer has been deployed or tested.

## 10. Evidence and verification language

Documentation must distinguish:

1. **Developer-confirmed local runtime verification:** The developer exercised the workflow locally and confirmed the observed result.
2. **Source-code evidence:** The implementation is present in the inspected repository.
3. **Automated-test evidence:** A test exists or has been executed; these are not interchangeable claims.
4. **Not tested:** The workflow has not been exercised in the stated environment.
5. **Production acceptance:** External deployment and operational acceptance have been established.

Do not convert source-code presence into a claim of runtime success. Do not convert an untested workflow into a failure. Do not claim production acceptance from local verification alone.

---

## Author
Ramalingam Jayavelu
Java Virtual Intern, Infosys Springboard
