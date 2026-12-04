# Milestone 2: Architecture

## 1. Integration with Milestone 1

Milestone 2 extends the existing application with sprint planning, task management, Kanban operations, and sprint reporting. It builds on the authentication, authorization, project, and employee foundations established in Milestone 1.

The existing identity and access-control flow remains unchanged.

- **Authentication:** Keycloak continues to handle user authentication through OpenID Connect. Spring Security validates access tokens, including the `neuroforge-api` audience.
- **User Resolution:** `AccessService.currentUser(Authentication)` resolves the authenticated identity to its corresponding PostgreSQL `UserAccount`. Terminated users are rejected from application access.
- **Project Access:** `Project` and `ProjectMembership` remain the source of truth for project ownership and membership. An active membership is identified by `endedAt IS NULL`.
- **Sprint and Task Access:** Sprint operations, task assignment, and task visibility use the existing project ownership and membership relationships.

Milestone 2 does not introduce a separate identity or project-access system. It uses the existing application model to enforce access to the new functionality.

## 2. Role and Permission Model

Access is determined by the user's role and their relationship with the relevant project.

| Role | Permissions |
|---|---|
| `ADMIN` | Full access to sprint, task, Kanban, and dashboard operations across projects. |
| `PROJECT_MANAGER` | Can create, update, and complete sprints, and create, edit, and assign tasks for projects they own. Can view sprint, task, and dashboard information for projects where they are active members. |
| `DEVELOPER` | Can view sprint, task, Kanban, and dashboard information for projects where they have active membership. Can update the status of tasks assigned to them. |
| `TESTER` | Can view sprint, task, Kanban, and dashboard information for projects where they have active membership. Can update the status of tasks assigned to them. |
| `DEVOPS_ENGINEER` | Can view sprint, task, Kanban, and dashboard information for projects where they have active membership. Can update the status of tasks assigned to them. |

Project ownership and active membership are checked independently of the role. Having a project-related role does not automatically grant access to every project.

Task status updates have an additional restriction: a developer, tester, or DevOps engineer can update the status only when the task is assigned to them and they remain an active member of the project.

## 3. Asynchronous Task Events: Transactional Outbox

Milestone 2 uses Apache Kafka to publish task-related events asynchronously.

The application must preserve task changes even when the Kafka broker is unavailable. It must also avoid publishing events for database transactions that have been rolled back.

The transactional outbox pattern addresses these requirements.

### 3.1 Recording Events

When a task is created or updated, `TaskService` performs the relevant database operations within a single `@Transactional` transaction.

Depending on the operation, this includes:

1. Saving the task.
2. Recording the associated status history when applicable.
3. Inserting a `PENDING` event into `kafka_outbox_events`.

The task changes and outbox record are committed together.

If the transaction rolls back, neither the task changes nor the corresponding outbox event is committed. Kafka publication is not performed directly inside the task request transaction.

### 3.2 Publishing Events

`TaskKafkaOutboxWorker` periodically checks the outbox table for events awaiting publication.

The worker claims eligible records, publishes their JSON payloads to the Kafka topic:

`neuroforge.task.events`

The event payload contains:

- `eventId`
- `eventType`
- `taskId`
- `projectId`
- `sprintId`
- `taskStatus`
- `priority`
- `storyPoints`
- `eventTimestamp`

The supported event types are:

- `TaskCreated`
- `TaskUpdated`
- `TaskCompleted`

### 3.3 Retry and Failure Handling

The outbox record tracks publication attempts and delivery state.

The worker handles publication failures by:

1. Recording the failed attempt.
2. Incrementing the attempt count.
3. Scheduling another attempt using the configured retry cooldown.
4. Marking the event as `FAILED` when the maximum attempt count is reached.

The outbox status records the event's progress through `PENDING`, `PROCESSING`, `PUBLISHED`, and `FAILED`.

This separates task persistence from event delivery. A temporary Kafka outage does not, by itself, prevent a task transaction from being committed.

### 3.4 Event Data

Event payloads contain the identifiers and task information required for downstream processing. Authentication credentials and unnecessary personal information are not included.

The `assigneeUserId` is an application user identifier and should be treated as such when designing downstream consumers and access to event data.

## 4. Sprint Burndown Calculation

`SprintDashboardService` calculates sprint burndown using task records and their status history.

The calculation considers the period from `sprint.startDate` through the earlier of the current date and `sprint.endDate`.

### 4.1 Ideal Remaining Work

The ideal burndown represents a linear reduction in remaining story points over the sprint duration.

- Starts at `totalStoryPoints` on the sprint start date.
- Decreases linearly throughout the sprint.
- Reaches `0.0` on the sprint end date.

This provides a reference for comparing actual progress against the planned rate of completion.

### 4.2 Actual Remaining Work

Actual remaining work is calculated from task status history.

For each day:

1. Consider tasks that existed on or before that day.
2. Determine the latest recorded status for each task as of that day.
3. Include the task's story points if its status was not `DONE`.
4. Sum the remaining story points.

This allows the dashboard to represent historical progress rather than relying only on the tasks' current statuses.

### 4.3 Calculation Limitations

The calculation accounts for days without status transitions by carrying forward the latest recorded status.

Tasks without status-history entries use their current task status as a fallback.

Consequently, historical results for tasks without recorded history may rely on present-day state. The burndown should therefore be interpreted with this limitation in mind.

---


## Author
Ramalingam Jayavelu
Java Virtual Intern, Infosys Springboard
