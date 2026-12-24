# Milestone 1: My Debugging Journey

I didn't build Milestone 1 in one straight line. I moved between authentication, Keycloak configuration, backend validation, email delivery, employee lifecycle rules, and the integration between all these parts.

I also worked with multiple AI agents inside the same project. They helped me investigate, implement, and verify things faster, but they did not always reach the correct conclusion on the first attempt. Some problems only became clear when I checked the live application, inspected the configuration, or compared what one agent reported with what another agent found.

This is my record of the problems I encountered, the decisions I made, and how I used AI while keeping the important engineering decisions in my hands.

---

## 1. Understanding the login flow

One of the first things I focused on was the login experience.

I wanted the user to sign in to NeuroForge Nexus without feeling that they had left the application. The authentication screen shown during the early setup was served by Keycloak. It already had the NeuroForge branding, but it was still the Keycloak-hosted login page.

![Keycloak-hosted NeuroForge Nexus login page](../images/login-page-provided-by-keycloak.png)

That screenshot captures the earlier login implementation. It is important to distinguish the appearance of the page from the responsibility for authentication.

I wanted Keycloak to remain responsible for authentication and credential validation. I did not want Angular or Spring Boot to collect a password and forward it to the backend. The application uses Authorization Code Flow with PKCE (S256), and Keycloak Direct Access Grants must remain disabled.

The application-origin `/auth` proxy became part of the solution. It allows the frontend to reach Keycloak through the application's origin while preserving Keycloak's role in the authentication flow.

The important distinction I learned here was that keeping the authentication experience under the application's URL does not mean the application should take ownership of user passwords.

## 2. The `/auth` path and the difference between configuration and reality

The Keycloak integration became more complicated when I introduced the `/auth` relative path.

The setup involved three local services:

- Angular frontend: `http://localhost:4200`
- Spring Boot backend: `http://localhost:8081`
- Keycloak: `http://localhost:8082`

Keycloak was configured with:

```properties
KC_HTTP_RELATIVE_PATH=/auth
KC_HOSTNAME=http://localhost:4200/auth
```

The Angular development proxy forwarded `/auth` to Keycloak without removing that path.

At first, different configuration files did not consistently reflect this architecture. Some URLs included `/auth`, while others did not. This was particularly important for the issuer URL, discovery document, and JWKS endpoint.

I learned not to assume that editing the realm import JSON or one configuration file automatically changes the live system. The running Keycloak instance has its own state, and an existing realm may not be re-imported just because its import file has changed.

The discovery document was checked at:

`http://localhost:4200/auth/realms/neuroforge-nexus/.well-known/openid-configuration`

It returned the expected issuer:

`http://localhost:4200/auth/realms/neuroforge-nexus`

The working backend settings were:

```properties
KEYCLOAK_ISSUER_URI=http://localhost:4200/auth/realms/neuroforge-nexus
KEYCLOAK_JWKS_URI=http://localhost:8082/auth/realms/neuroforge-nexus/protocol/openid-connect/certs
```

The direct JWKS endpoint was also checked and returned HTTP 200.

That was the point where I stopped treating the URL mismatch as a theoretical configuration issue and checked the actual endpoints.

## 3. The 401 problem: a token was being sent, but the backend rejected it

Another frustrating stage came after the frontend was successfully sending an Authorization bearer token.

The request reached the backend, but the backend still returned `401 Unauthorized`.

That told me something useful: seeing an Authorization header in the browser was not enough to conclude that authentication was working end to end.

The backend had to validate the token itself. The relevant checks included:

- Token signature validation using Keycloak's signing keys.
- Issuer validation.
- Audience validation against `neuroforge-api`.
- Subject and email claims.
- Mapping application roles from PostgreSQL rather than trusting a role supplied by the frontend.

The issuer and JWKS path mismatch became a key part of the investigation. The discovery document and the direct JWKS endpoint had to agree with the actual Keycloak deployment.

Once the correct `/auth` path was used for the issuer and JWKS configuration, the authentication flow finally worked.

The lesson was straightforward: a frontend request carrying a token is only one part of authentication. The backend must independently validate that token against the correct identity provider configuration.

## 4. Initial-admin registration and Keycloak required actions

The initial-admin registration flow exposed another set of Keycloak problems.

I encountered authentication logs containing `expired_code`, followed by an error involving a required-action provider with a `null` identifier. The login attempt for the configured initial-admin email was also failing.

The realm configuration contained `VERIFY_EMAIL` and `UPDATE_PASSWORD` required-action settings. However, the live realm did not necessarily reflect changes made to the import JSON.

This distinction mattered because the realm already existed. Updating the JSON file did not mean the running realm had been updated.

The investigation included:

- Checking the live realm rather than relying only on the import file.
- Reviewing Keycloak 26.0.7 required-action provider identifiers.
- Checking the frontend authentication interceptor and callback state handling.
- Reviewing the required-action configuration.
- Correcting bootstrap and provider configuration where necessary.

There were also differences between the employee provisioning flow and initial-admin registration.

For employee provisioning, the administrator manually verifies ownership of the employee's email address before provisioning the account. Employees should not then be forced through Keycloak's `VERIFY_EMAIL` action. A forced first-login password change was also not part of the intended workflow.

The initial-admin registration flow had its own validation and required-action requirements. I had to keep these workflows separate rather than applying one global rule to every account.

## 5. Working with Antigravity and Copilot in the same workspace

I did not use one AI agent for every part of the project. I used different agents for investigation and implementation, and compared their findings.

One example was the Keycloak email-provider investigation.

Antigravity investigated the live `neuroforge-nexus` realm and identified that the custom `neuroforgeInitialAdminRegistrationId` attribute was being discarded because of Keycloak 26.0.7 Declarative User Profile settings.

At the same time, Copilot was working on the Java email-sender provider and its runtime configuration.

The workspace screenshot captures both agents working alongside each other:

![Antigravity and Copilot working together in the VS Code workspace](../images/copilot-and-antigravity-working-together-in-one-workspace.png)

The investigation and implementation were different jobs:

- Antigravity helped identify the live Keycloak configuration issue.
- Copilot worked on the email-sender provider implementation and Docker configuration.
- I could inspect the source code, terminal output, and both agents' explanations in the same workspace.

The work included configuring the Brevo email sender provider using:

```properties
spi-email-sender-provider-default=brevo
```

The Docker Compose image was rebuilt, and runtime email health was checked.

This was a useful example of parallel AI-assisted development. One agent could investigate the identity-provider configuration while another worked on the application-side integration. I still needed to check that the proposed fix addressed the actual root cause.

## 6. The initial-admin identity recovery decision

A particularly important moment came when the initial-admin registration flow encountered an existing Keycloak identity.

The configured `initial-admin` email already matched an identity in Keycloak, but that identity did not have the registration ownership marker expected by the application.

The backend correctly refused to adopt that identity automatically and returned a `503` response. This was a security boundary, not simply an error to bypass.

The Keycloak SPI fix had been built and its tests were passing, but the agent did not continue with an automatic identity reconciliation. It paused and asked me to decide what should happen.

![Copilot asking for a human decision during initial-admin identity recovery](../images/copilot-while-developing-deciding-as-human-in-the-loop-carefully-considering.png)

The available choices included leaving the identity blocked, authorizing a reviewed reconciliation, giving other instructions, or entering a custom response.

I treated this as a decision that required human approval. An existing identity should not be silently adopted just because its email matches a configured address. The application needs evidence that the identity belongs to the intended registration flow.

This was one of the clearest examples of how I wanted to use AI in this project: let the agent investigate and prepare a fix, but stop before a sensitive security or identity decision that belongs to me.

## 7. Email delivery and the Brevo webhook race

During a later review, a potential race condition was identified in the Brevo email-delivery flow.

The reported sequence was:

1. The application saves an email delivery record as `PENDING`.
2. It sends the email through Brevo.
3. It saves the provider message ID and updates the record to `ACCEPTED`.
4. A Brevo webhook may arrive before the provider message ID has been saved.
5. The webhook event may be recorded without matching the delivery log.
6. A repeated webhook may then be ignored because the event has already been processed.

The result could be a delivery record remaining in `ACCEPTED` even though a webhook had already arrived.

This was a review finding, not a confirmed loss of email delivery. The proposed direction was to retain unmatched webhook events as pending and reconcile them when the provider message ID becomes available.

I did not expand the implementation scope just to address every lower-priority finding during finalization. I recorded it as something that needs a focused correction and tests.

## 8. Business rules that needed to be made explicit

Some of the difficult work was not caused by a technical error. It came from making sure that the application behaved according to the actual business rules.

As the workflows developed, I clarified several rules with the agents.

### Employment lifecycle

The approved employment statuses are:

```text
ACTIVE
IN_NOTICE_PERIOD
TERMINATED
```

`NOT_EMPLOYED` was an incorrect earlier value. I corrected the intended terminology rather than allowing different parts of the project to use different lifecycle states.

The notice period is calculated in calendar days and controlled through an environment variable:

```properties
NOTICE_PERIOD_DAYS=90
```

The default is 90 days, but the duration must not be hardcoded into business logic.

### Administrator responsibility

An administrator must remain `ACTIVE` while holding administrator responsibility and cannot terminate themselves.

Administrator transfer is a separate workflow. The recipient does not necessarily need to be an existing employee. The recipient must complete the protected `/register-admin` validation and registration flow before receiving administrator access.

I kept this separate from ordinary employee provisioning.

### Resignation requests

An administrator must be able to approve or deny a resignation request.

A denial requires an internal rejection reason. When a request is denied:

- The employee remains `ACTIVE`.
- A three-month cooldown begins.
- The internal rejection reason must not be displayed to the employee.

During issue collection, I found that the pending resignation interface showed an Approve action but did not provide a Deny action. I recorded this as a missing workflow capability rather than allowing an agent to make an unrequested change while I was still collecting issues.

These decisions mattered because an application can compile and pass tests while still implementing the wrong business rule.

## 9. Database migrations and verification

The project uses Flyway to manage database schema changes.

During the debugging and validation work, an agent reported that migrations V1 through V6 had been validated and replayed. Later reviews also examined the migration history and related application changes.

I treated migration reports as evidence to review, not as a reason to reset the database.

The project already had application state that needed to be preserved. I did not want a debugging shortcut that deleted existing data, recreated the database, or removed Keycloak volumes just to make a test pass.

The same principle applied to Docker and Keycloak: understand the current state before changing it.

## 10. Using multiple AI agents without handing over engineering responsibility

I used several AI tools during Milestone 1:

- **GitHub Copilot:** implementation and code-level corrections.
- **Antigravity:** investigation and independent diagnosis.
- **Cline with NVIDIA Nemotron:** additional inspection and review.
- **Codex:** engineering discussion, reasoning, review, and documentation.

The benefit was not that every agent was always right. The benefit was being able to divide work and compare independent findings.

I also learned that a large model or a confident report does not guarantee a correct inspection. An agent's report is a claim that needs to be checked against the source, runtime, or test evidence.

I wanted AI to accelerate the work, not silently make every decision. The identity-recovery checkpoint is a good example: the agent could prepare the technical change, but I still had to decide whether the identity operation was safe.

## 11. Learning when to stop auditing

As the project grew, I started spending too much time asking agents to inspect small issues repeatedly.

A later read-only audit identified several configuration and documentation risks:

- Inconsistent `/auth` paths in checked-in defaults and documentation.
- Missing or unclear setup instructions for `NOTICE_TIMER_CLIENT_SECRET`.
- An invalid example value for `ADMIN_TRANSFER_TOKEN_ENCRYPTION_KEY`.
- The Brevo webhook reconciliation race.
- An incorrect milestone documentation link.

These were useful findings, but they were not all equally urgent. The live authentication setup was working, and I did not want to risk it by changing configuration blindly.

I decided to stop repeating broad audits and focus on the core functionality and essential verification. Lower-priority findings could be recorded for later work.

That was also a lesson in using AI economically. More prompts and more audits do not automatically produce more engineering value. At some point, the next useful step is to finish the work already in front of me.

## 12. Preserving the repository before finalization

Before organizing the Milestone 1 work into commits, I created a local recovery snapshot.

The local tag was:

```text
local-snapshot-20261203-182544
```

The snapshot folder was:

```text
C:\Users\Ramalingam\neuroforge-nexus-local-snapshot-20261203-182544
```

I kept this snapshot separate from the working repository.

A later read-only inventory reported:

- 68 modified tracked files.
- 84 untracked files.
- 2 generated files excluded from the proposed commit inventory.
- 82 eligible untracked files.
- 150 files in the resulting inventory.
- 0 staged paths at the time of that audit.

I also encountered the generated directory:

```text
frontend/.tsupgrader/
```

It was not project source that I wanted to commit. I added it to `.gitignore` so generated upgrade-tool artifacts would stay out of version control.

## 13. Organizing the Git history

I wanted the final Git history to explain the work rather than hide it inside one enormous commit.

The plan was to split the changes into logical commits, using uppercase Conventional Commit types and separate `Why`, `What`, and `How` sections in each commit message.

I kept Git operations under my own control. The agents could suggest a file-to-commit mapping, but I would run the Git commands myself.

The branch being finalized was:

```text
release/milestone-1-finalization
```

The remote was:

```text
origin
```

The push command prepared for the branch was:

```powershell
git push -u origin release/milestone-1-finalization
```

I have not recorded a successful push here because the command being prepared is not proof that the remote accepted it. The final push result should be recorded after checking the actual terminal output.

---

## What I learned from this milestone

The most useful part of Milestone 1 was not simply getting Angular, Spring Boot, PostgreSQL, and Keycloak to run together.

I learned to distinguish between:

- A configuration file and the live configuration.
- A token being sent and a token being accepted.
- A successful build and a correct runtime workflow.
- An AI agent's explanation and a verified root cause.
- A technical fix and a decision that requires human approval.
- A reported test result and a test run that I have personally verified.

I used AI to investigate unfamiliar parts of Keycloak, move between Java and Docker configuration, compare findings, and reduce the time spent searching through the project manually. But I still had to understand what was changing, decide which business rules were correct, protect existing data, and decide when a proposed operation was too sensitive to automate.

That is how I want to continue building NeuroForge Nexus: AI-assisted, but user-owned. The agents can help me move faster. The engineering decisions remain mine.

---

## Author

Ramalingam Jayavelu
Java Virtual Intern, Infosys Springboard


Portfolio: [linga.engineer](https://linga.engineer)

GitHub: [lingarobotics](https://github.com/lingarobotics)

Project: [NeuroForge Nexus](https://github.com/lingarobotics/neuroforge-nexus)

Email: contact@linga.engineer