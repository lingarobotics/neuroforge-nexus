# Milestone 2: API and Database Reference

This document describes the database changes and REST API endpoints introduced in Milestone 2. It covers sprint management, task management, Kanban operations, sprint reporting, and asynchronous task-event processing.

## 1. Database Changes

Milestone 2 introduces four tables through the Flyway migration `V8__milestone2_sprint_task_kafka.sql`.

The migration adds these tables to the existing `neuroforge` schema. Previous migrations (`V1`–`V7`) remain unchanged.

### 1.1 `sprints`

Stores sprint information associated with a project.

| Column | Purpose |
|---|---|
| `id` | Primary key |
| `project_id` | Reference to the owning project |
| `name` | Sprint name |
| `goal` | Sprint objective |
| `start_date` | Planned start date |
| `end_date` | Planned end date |
| `status` | `ACTIVE` or `COMPLETED` |
| `created_by` | User who created the sprint |
| `completed_at` | Sprint completion timestamp |
| `created_at` | Record creation timestamp |
| `updated_at` | Last update timestamp |

The database enforces `end_date > start_date`.

### 1.2 `tasks`

Stores work items assigned to a sprint and project.

| Column | Purpose |
|---|---|
| `id` | Primary key |
| `project_id` | Reference to the owning project |
| `sprint_id` | Reference to the sprint |
| `title` | Task title |
| `description` | Task details |
| `assignee_id` | Assigned user |
| `created_by` | User who created the task |
| `priority` | `LOW`, `MEDIUM`, `HIGH`, or `CRITICAL` |
| `status` | `TODO`, `IN_PROGRESS`, or `DONE` |
| `story_points` | Task estimate, constrained to 1–100 |
| `completed_at` | Task completion timestamp |
| `created_at` | Record creation timestamp |
| `updated_at` | Last update timestamp |

Project, sprint, assignee, and creator references are maintained through foreign keys.

### 1.3 `task_status_history`

Maintains a record of task status changes.

| Column | Purpose |
|---|---|
| `id` | Primary key |
| `task_id` | Task associated with the change |
| `sprint_id` | Sprint associated with the task |
| `previous_status` | Status before the transition |
| `new_status` | Status after the transition |
| `story_points` | Story-point value recorded for the change |
| `changed_by` | User who performed the change |
| `changed_at` | Timestamp of the transition |

This table provides the historical records used to track task progress and support sprint reporting.

### 1.4 `kafka_outbox_events`

Stores task-related events before they are published to Kafka.

| Column | Purpose |
|---|---|
| `id` | Primary key |
| `event_id` | Unique event identifier |
| `event_type` | `TaskCreated`, `TaskUpdated`, or `TaskCompleted` |
| `topic` | Kafka topic |
| `event_key` | Kafka message key |
| `task_id` | Associated task |
| `project_id` | Associated project |
| `sprint_id` | Associated sprint |
| `task_status` | Task status associated with the event |
| `payload` | Event data stored as `jsonb` |
| `status` | `PENDING`, `PROCESSING`, `PUBLISHED`, or `FAILED` |
| `attempts` | Number of publication attempts |
| `max_attempts` | Maximum permitted attempts |
| `next_attempt_at` | Next scheduled retry time |
| `locked_by` | Worker holding the event claim |
| `locked_at` | Time the event was claimed |
| `last_attempt_at` | Most recent publication attempt |
| `published_at` | Successful publication timestamp |
| `last_error` | Details of the most recent publication error |
| `created_at` | Record creation timestamp |
| `updated_at` | Last update timestamp |

The outbox table records events in the database before the publisher sends them to Kafka. It also maintains publication state and retry information.

## 2. REST API Reference

The Milestone 2 endpoints are exposed under the `/api/v1` base path.

### 2.1 Sprint Management

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/projects/{projectId}/sprints` | Creates a sprint for the specified project. |
| `GET` | `/projects/{projectId}/sprints?status=ACTIVE\|COMPLETED` | Lists project sprints, optionally filtered by status. |
| `GET` | `/sprints/active` | Lists active sprints accessible to the authenticated user. |
| `GET` | `/sprints/completed` | Lists completed sprints accessible to the authenticated user. |
| `GET` | `/sprints/{sprintId}` | Retrieves sprint details. |
| `PATCH` | `/sprints/{sprintId}` | Updates sprint details or status. |

Sprint creation is restricted to administrators and project managers who own the relevant project.

### 2.2 Task Management

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/sprints/{sprintId}/tasks` | Creates a task within the specified sprint. |
| `GET` | `/sprints/{sprintId}/tasks` | Lists sprint tasks. Supports filtering by status, priority, and assignee. |
| `GET` | `/projects/{projectId}/tasks` | Lists tasks belonging to a project. |
| `GET` | `/tasks/my` | Retrieves tasks assigned to the authenticated user. |
| `GET` | `/tasks/{taskId}` | Retrieves task details. |
| `PATCH` | `/tasks/{taskId}` | Updates task fields. |
| `PATCH` | `/tasks/{taskId}/assign` | Assigns or unassigns a task. |
| `PATCH` | `/tasks/{taskId}/status` | Updates the task status. |

The sprint task-list endpoint supports these query parameters:

- `status`: Filter by task status.
- `priority`: Filter by task priority.
- `assigneeUserId`: Filter by assigned user.

Task creation, general updates, and assignment are restricted to administrators and project managers who own the relevant project.

Status updates are also available to the assigned user when they are an active member of the project.

### 2.3 Kanban Board

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/sprints/{sprintId}/kanban` | Retrieves sprint tasks grouped by Kanban status. |

The response groups tasks into three columns:

- `todo`
- `inProgress`
- `done`

The board uses task status as its basis. Status changes are handled through the task status endpoint.

### 2.4 Sprint Dashboard

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/sprints/{sprintId}/dashboard` | Retrieves sprint metrics and progress information. |

The dashboard provides:

- Sprint progress and completion percentages.
- Task completion metrics.
- Velocity information.
- Historical burndown data.

These values are derived from sprint tasks and their recorded status history.

## 3. API and Database Relationship

The database and API layers work together to maintain sprint and task state.

- Sprint endpoints operate on project-associated sprint records.
- Task endpoints manage work items within their project and sprint.
- Task status changes maintain historical records.
- The dashboard uses task and history data to calculate sprint progress.
- Task mutations generate outbox records for asynchronous event publication.

The database remains the source of truth for application state. Kafka handles the asynchronous delivery of task events rather than replacing the REST API or database workflow.

---


## Author
Ramalingam Jayavelu
Java Virtual Intern, Infosys Springboard