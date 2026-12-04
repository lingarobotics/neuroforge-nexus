# Milestone 2: Design Decisions

This document records the design decisions made while implementing Sprint and Task Management in NeuroForge Nexus.

The focus is on why particular approaches were selected, which system constraints they address, and how they affect the behaviour of the application.

## 1. Extend the Existing Foundation

**Decision:** Implement Milestone 2 as an extension of Milestone 1 rather than introducing separate authentication, authorization, or project-management foundations.

**Reasoning:**

Milestone 1 already established the application's identity model, employee lifecycle, project ownership, and team membership. Reimplementing these capabilities would introduce duplicate sources of truth and increase the possibility of inconsistent access decisions.

Milestone 2 therefore reuses:

- Keycloak for authentication.
- Spring Security for JWT validation.
- PostgreSQL `UserAccount` records for application identity.
- `Project` and `ProjectMembership` for project relationships.
- Existing employment-status rules for account eligibility.

**Result:** Sprint and task operations use the same identity and access-control foundation as the rest of the application.

## 2. Keep Project Membership as the Access Boundary

**Decision:** Use project ownership and active project membership to determine access to sprint and task resources.

**Reasoning:**

A user's application role alone should not grant access to every project. Project-specific operations must also consider the user's relationship with the requested project.

The implementation distinguishes between:

- Administrators, who have cross-project access.
- Project managers, whose management permissions depend on project ownership.
- Other project members, whose visibility depends on active membership.

Developers, testers, and DevOps engineers can update the status of tasks assigned to them when they remain active members of the relevant project.

Task assignment eligibility is also checked against project membership and employment eligibility.

**Result:** Access decisions consider both role and project relationship. This prevents project-level authorization from being reduced to a simple role check.

## 3. Separate Sprint Management from Task Execution

**Decision:** Represent sprints and tasks as separate domain entities with an explicit relationship.

**Reasoning:**

A sprint defines a time-bound planning period and goal. A task represents an individual unit of work that can be assigned, prioritized, estimated, and tracked.

Combining both into a single entity would make it difficult to manage task-level changes independently from sprint-level operations.

The database therefore maintains:

- `sprints` for planning and completion.
- `tasks` for individual work items.
- Foreign-key relationships connecting tasks to their project and sprint.

**Result:** Sprint planning and task execution remain separate responsibilities while retaining their project and sprint relationships.

## 4. Restrict Sprint and Task Management Operations

**Decision:** Separate management permissions from task execution permissions.

**Reasoning:**

Not every project member should be able to create sprints, change task assignments, or modify arbitrary task details.

Project managers who own a project can manage its sprints and tasks. Administrators retain cross-project management access.

Developers, testers, and DevOps engineers can view resources within their active projects and update the status of tasks assigned to them.

This gives team members the ability to report work progress without granting them unrestricted control over project planning and task allocation.

**Result:** Planning and assignment remain controlled operations, while task execution remains accessible to the responsible team member.

## 5. Preserve Task Status History

**Decision:** Store task status transitions separately in `task_status_history`.

**Reasoning:**

A task's current status only describes its present state. It does not explain how the task reached that state.

For example, a task may move from `TODO` to `IN_PROGRESS`, return to `TODO`, and later move to `DONE`.

If only the current status were stored, the earlier transitions would be lost. This would limit historical reporting and make it difficult to reconstruct sprint progress.

The history table records the previous status, new status, associated task and sprint, story-point value, user responsible for the change, and timestamp.

**Result:** Task progress can be examined over time rather than relying exclusively on the latest task record.

## 6. Use Story Points for Sprint Progress

**Decision:** Use story points as the estimation unit for sprint workload and velocity.

**Reasoning:**

Task counts alone do not represent the amount of work completed. Completing five small tasks is not necessarily equivalent to completing five complex tasks.

Story points provide an estimate of relative task effort. They allow sprint reporting to consider both task completion and the estimated workload.

The implementation accepts values from `1` to `100` and uses completed task story points when calculating sprint velocity.

**Result:** Sprint reporting includes workload-based measurements instead of depending only on task counts.

## 7. Calculate Burndown from Historical State

**Decision:** Calculate actual sprint burndown using task status history rather than plotting only the current task status.

**Reasoning:**

A burndown chart should represent how remaining work changed during the sprint.

Using only current task statuses would apply today's state to historical dates and produce misleading results.

The dashboard instead reconstructs each day's remaining work using the latest recorded task status as of that day. The ideal remaining-work line provides a linear reference from the sprint's initial story points to zero at the planned end date.

There is one limitation: tasks without history entries use their current status as a fallback. Historical results for those tasks cannot be reconstructed with the same accuracy as tasks with recorded transitions.

**Result:** Burndown reporting uses historical records wherever available and documents the limitations of incomplete history.

## 8. Use Kafka for Asynchronous Task Events

**Decision:** Use Apache Kafka to publish task-related events asynchronously instead of making Kafka publication part of the synchronous task request.

**Reasoning:**

Task creation and updates must remain available even when the Kafka broker is temporarily unavailable.

The REST API handles the immediate application operation, while Kafka provides a separate mechanism for delivering task events.

This separates two responsibilities:

- PostgreSQL maintains application state.
- Kafka transports task events for asynchronous processing.

The browser continues to retrieve application data through the REST API. Kafka is not used as a replacement for the API or as a direct mechanism for synchronizing Kanban screens.

**Result:** Task persistence and event delivery are separate operations. Temporary broker unavailability does not need to prevent normal task transactions from succeeding.

## 9. Use the Transactional Outbox Pattern

**Decision:** Store task-event records in PostgreSQL within the same transaction as the corresponding task changes.

**Reasoning:**

Publishing directly to Kafka from a task-service transaction creates a consistency problem.

For example:

- The task could be committed while Kafka publication fails.
- An event could be published even though the database transaction later rolls back.

The transactional outbox pattern addresses this by recording the event in `kafka_outbox_events` within the same database transaction as the task operation.

`TaskKafkaOutboxWorker` publishes committed outbox records separately.

This means a rolled-back task transaction cannot leave behind a committed outbox event for publication.

**Result:** Task persistence and event recording share one database transaction, reducing the risk of database and event-delivery inconsistency.

## 10. Track Event Delivery and Retry Failures

**Decision:** Maintain publication state and retry information in the outbox table.

**Reasoning:**

Asynchronous publication can fail for temporary reasons, including broker unavailability or network interruptions.

A failed publication should not immediately result in the event being discarded.

The worker tracks:

- Publication status.
- Number of attempts.
- Maximum permitted attempts.
- Next retry time.
- Worker claim information.
- Last attempt and error details.
- Successful publication timestamp.

Events are retried according to the configured cooldown and maximum-attempt policy. Events that exhaust their permitted attempts are marked `FAILED`.

**Result:** Event delivery has a persistent operational record, making retries and failures visible instead of relying only on application logs.

## 11. Keep Event Payloads Focused

**Decision:** Publish task-related application data rather than authentication credentials or unnecessary personal information.

**Reasoning:**

Downstream event processing needs enough information to identify the affected task and understand the change.

The payload therefore includes event identifiers, task and project references, status, priority, story points, and event timestamp.

Authentication tokens, passwords, and unnecessary employee information do not belong in these messages.

**Result:** Events remain focused on their business purpose and avoid carrying unrelated identity information.

## 12. Keep Kanban as a View of Task State

**Decision:** Implement Kanban as a presentation of persisted task status rather than maintaining an independent board state.

**Reasoning:**

The three Kanban columns represent the task statuses:

- `TODO`
- `IN_PROGRESS`
- `DONE`

Moving a task between columns updates its task status through the backend API. The resulting state is stored in PostgreSQL and recorded in status history.

Maintaining a separate board-specific state would create two places to represent the same task status and could lead to inconsistencies.

The accessible status-selection controls provide an alternative to drag-and-drop interaction.

**Result:** Kanban, task details, and sprint reporting use the same underlying task state.

## 13. Keep Sprint Reporting Derived from Application Data

**Decision:** Calculate dashboard metrics from sprint, task, and status-history records instead of maintaining independent copies of those values.

**Reasoning:**

Task counts, completed story points, velocity, and completion percentages are derived from the application's persisted records.

Maintaining separate manually updated dashboard values would introduce additional synchronization requirements and create opportunities for stale reporting.

The dashboard therefore uses the existing task and sprint data as its basis.

**Result:** Dashboard metrics remain connected to the underlying application state without introducing another source of truth.

---

## Closing Note

Milestone 2 extends the system beyond employee and project management into the coordination of planned and ongoing engineering work.

The implementation decisions prioritize consistent access control, clear ownership of application data, traceable task progress, and reliable asynchronous event recording.

The central design principle is to keep PostgreSQL as the source of truth, use the existing project and identity model, and introduce asynchronous processing without making core task operations dependent on Kafka availability.