# Milestone 2: Sprint and Task Management

**Project:** NeuroForge Nexus  
**Milestone:** Two  
**Technology:** Angular 20, Java 25, Spring Boot, PostgreSQL 16, Flyway, Apache Kafka, Keycloak 26.0.7

## 1. Purpose

Milestone 2 extends the Milestone 1 foundation with sprint planning, task management, Kanban-based execution, story-point estimation, sprint progress tracking, and asynchronous task-event publishing through Apache Kafka.

The existing Milestone 1 capabilities remain intact. Authentication, PostgreSQL-backed authorization, employee provisioning, employment lifecycle management, and project membership are reused by the new modules.

Milestone 2 builds on the existing project and team structure rather than introducing separate identity or access-management workflows.

## 2. Implemented Modules

- **Sprint Management:** Create, list, filter, view, update, and complete sprints associated with existing projects.
- **Task Management and Assignment:** Create and update tasks, filter task lists, manage assignments, and track task ownership within project teams.
- **Kanban Board:** Three-column task board (`To Do`, `In Progress`, `Done`) with drag-and-drop interaction and accessible status-selection controls. Task status changes are persisted in PostgreSQL.
- **Story Points and Velocity:** Assign story-point estimates from `1` to `100` and calculate sprint velocity from completed task story points.
- **Sprint Dashboard:** Track task counts, story points, completion percentages, velocity, completed sprint counts, and historical burndown using task and status-history data.
- **Apache Kafka Task Events:** Publish `TaskCreated`, `TaskUpdated`, and `TaskCompleted` events through a transactional outbox backed by `kafka_outbox_events`. `TaskKafkaOutboxWorker` handles asynchronous publication to the `neuroforge.task.events` topic, including retry and failure handling.

## 3. Documentation

The following documents describe the implementation and the decisions behind it.

- [ARCHITECTURE.md](./ARCHITECTURE.md)  
  Describes module relationships, authentication and authorization integration, project-access boundaries, Kafka event processing, and sprint burndown calculation.

- [API_AND_DATABASE.md](./API_AND_DATABASE.md)  
  Documents the REST API endpoints under `/api/v1`, Flyway V8 migration, database tables, and their relationships.

- [DESIGN_DECISIONS.md](./DESIGN_DECISIONS.md)  
  Records the engineering decisions behind the Milestone 2 implementation, including the transactional outbox pattern, project-access rules, task lifecycle, and sprint progress tracking.