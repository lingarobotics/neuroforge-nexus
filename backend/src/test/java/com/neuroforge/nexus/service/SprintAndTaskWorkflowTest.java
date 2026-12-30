package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.neuroforge.nexus.api.Milestone2Models.AssignTaskRequest;
import com.neuroforge.nexus.api.Milestone2Models.CreateSprintRequest;
import com.neuroforge.nexus.api.Milestone2Models.CreateTaskRequest;
import com.neuroforge.nexus.api.Milestone2Models.KanbanBoardDto;
import com.neuroforge.nexus.api.Milestone2Models.SprintDashboardDto;
import com.neuroforge.nexus.api.Milestone2Models.SprintDto;
import com.neuroforge.nexus.api.Milestone2Models.TaskDto;
import com.neuroforge.nexus.api.Milestone2Models.UpdateSprintRequest;
import com.neuroforge.nexus.api.Milestone2Models.UpdateTaskStatusRequest;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.KafkaEventType;
import com.neuroforge.nexus.domain.KafkaOutboxEvent;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.ProjectMembership;
import com.neuroforge.nexus.domain.SprintStatus;
import com.neuroforge.nexus.domain.Task;
import com.neuroforge.nexus.domain.TaskPriority;
import com.neuroforge.nexus.domain.TaskStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.KafkaOutboxEventRepository;
import com.neuroforge.nexus.repository.ProjectMembershipRepository;
import com.neuroforge.nexus.repository.ProjectRepository;
import com.neuroforge.nexus.repository.SprintRepository;
import com.neuroforge.nexus.repository.TaskRepository;
import com.neuroforge.nexus.repository.TaskStatusHistoryRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=PUBLIC",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.url=jdbc:h2:mem:milestone2-workflow;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class SprintAndTaskWorkflowTest {
    @Autowired private UserRepository users;
    @Autowired private ProjectRepository projects;
    @Autowired private ProjectMembershipRepository memberships;
    @Autowired private SprintRepository sprints;
    @Autowired private TaskRepository tasks;
    @Autowired private TaskStatusHistoryRepository history;
    @Autowired private KafkaOutboxEventRepository outboxEvents;
    @Autowired private AuditLogRepository auditLogs;

    private Clock clock;
    private SprintService sprintService;
    private TaskService taskService;
    private SprintDashboardService dashboardService;

    private UserAccount admin;
    private UserAccount pm;
    private UserAccount devMember;
    private UserAccount outsiderDev;
    private UserAccount terminatedDev;
    private Project project;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC);
        TaskEventOutboxService outboxService = new TaskEventOutboxService(
                outboxEvents, clock, "neuroforge.task.events", 5);
        sprintService = new SprintService(sprints, projects, memberships, tasks, auditLogs, clock);
        taskService = new TaskService(
                tasks, history, sprintService, projects, memberships, users, outboxService, auditLogs, clock);
        dashboardService = new SprintDashboardService(sprintService, sprints, tasks, history, clock);

        admin = saveUser("ADMIN", "sub-admin", "Admin User", "admin@test.local", AppRole.ADMIN, EmploymentStatus.ACTIVE);
        pm = saveUser("EMPLOYEE_0001", "sub-pm", "Project Manager", "pm@test.local", AppRole.PROJECT_MANAGER, EmploymentStatus.ACTIVE);
        devMember = saveUser("EMPLOYEE_0002", "sub-dev1", "Dev Member", "dev1@test.local", AppRole.DEVELOPER, EmploymentStatus.ACTIVE);
        outsiderDev = saveUser("EMPLOYEE_0003", "sub-dev2", "Outsider Dev", "dev2@test.local", AppRole.DEVELOPER, EmploymentStatus.ACTIVE);
        terminatedDev = saveUser("EMPLOYEE_0004", "sub-dev3", "Terminated Dev", "dev3@test.local", AppRole.DEVELOPER, EmploymentStatus.TERMINATED);

        project = new Project();
        project.name = "Nexus Platform";
        project.description = "Core delivery project";
        project.status = "ACTIVE";
        project.owner = pm;
        project = projects.saveAndFlush(project);

        addMember(project, pm);
        addMember(project, devMember);
        addMember(project, terminatedDev);
    }

    @Test
    void sprintCreationValidatesDatesAndAuthorization() {
        ResponseStatusException badDates = assertThrows(ResponseStatusException.class, () ->
                sprintService.create(pm, project.id, new CreateSprintRequest(
                        "Sprint 1", "Deliver core", LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10))));
        assertEquals(HttpStatus.BAD_REQUEST, badDates.getStatusCode());

        ResponseStatusException forbidden = assertThrows(ResponseStatusException.class, () ->
                sprintService.create(devMember, project.id, new CreateSprintRequest(
                        "Sprint 1", "Deliver core", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 14))));
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode());

        SprintDto created = sprintService.create(pm, project.id, new CreateSprintRequest(
                "Sprint 1", "Deliver auth and board", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 14)));
        assertEquals(SprintStatus.ACTIVE, created.status());
        assertEquals(0, created.totalTasks());
        assertEquals(0.0, created.completionPercentage());
    }

    @Test
    void taskAssignmentAndStatusUpdatesEnforceMembershipAndEmitKafkaOutbox() {
        SprintDto sprint = sprintService.create(pm, project.id, new CreateSprintRequest(
                "Sprint 2", "Task workflow", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 14)));

        // Non-member cannot be assigned
        ResponseStatusException nonMemberErr = assertThrows(ResponseStatusException.class, () ->
                taskService.create(pm, sprint.id(), new CreateTaskRequest(
                        "Build Kanban", "UI + API", outsiderDev.userId, TaskPriority.HIGH, 5)));
        assertEquals(HttpStatus.BAD_REQUEST, nonMemberErr.getStatusCode());

        // Terminated employee cannot be assigned
        ResponseStatusException terminatedErr = assertThrows(ResponseStatusException.class, () ->
                taskService.create(pm, sprint.id(), new CreateTaskRequest(
                        "Build Kanban", "UI + API", terminatedDev.userId, TaskPriority.HIGH, 5)));
        assertEquals(HttpStatus.NOT_FOUND, terminatedErr.getStatusCode());

        // Valid task creation
        TaskDto task = taskService.create(pm, sprint.id(), new CreateTaskRequest(
                "Login page", "Keycloak PKCE", devMember.userId, TaskPriority.CRITICAL, 5));
        assertEquals(TaskStatus.TODO, task.status());
        assertEquals(devMember.userId, task.assigneeUserId());

        Task persistedTask = tasks.findById(task.id()).orElseThrow();
        assertEquals(
                LocalDateTime.of(2026, 12, 4, 10, 0),
                persistedTask.createdAt);

        // Outsider cannot view or update status
        ResponseStatusException outsiderRead = assertThrows(ResponseStatusException.class, () ->
                taskService.getById(outsiderDev, task.id()));
        assertEquals(HttpStatus.FORBIDDEN, outsiderRead.getStatusCode());

        // Assigned developer can move their task to IN_PROGRESS and DONE
        TaskDto inProgress = taskService.updateStatus(
                devMember, task.id(), new UpdateTaskStatusRequest(TaskStatus.IN_PROGRESS));
        assertEquals(TaskStatus.IN_PROGRESS, inProgress.status());
        assertNull(inProgress.completedAt());

        TaskDto done = taskService.updateStatus(
                devMember, task.id(), new UpdateTaskStatusRequest(TaskStatus.DONE));
        assertEquals(TaskStatus.DONE, done.status());
        assertNotNull(done.completedAt());

        // Kanban grouping reflects real DB state
        KanbanBoardDto kanban = taskService.getKanban(devMember, sprint.id());
        assertEquals(0, kanban.todo().size());
        assertEquals(0, kanban.inProgress().size());
        assertEquals(1, kanban.done().size());

        // Verify Kafka outbox events (TaskCreated, TaskUpdated, TaskCompleted)
        List<KafkaOutboxEvent> events = outboxEvents.findAllByTaskIdOrderByIdAsc(task.id());
        assertEquals(3, events.size());
        assertEquals(KafkaEventType.TaskCreated, events.get(0).eventType);
        assertEquals(KafkaEventType.TaskUpdated, events.get(1).eventType);
        assertEquals(KafkaEventType.TaskCompleted, events.get(2).eventType);
        assertEquals(task.id(), events.get(2).taskId);
        assertEquals(project.id, events.get(2).projectId);
        assertEquals(sprint.id(), events.get(2).sprintId);
        assertTrue(!events.get(2).payload.containsKey("password"));

        // Reassigning back to null works for PM
        TaskDto unassigned = taskService.assign(pm, task.id(), new AssignTaskRequest(null));
        assertNull(unassigned.assigneeUserId());
    }

    @Test
    void dashboardCalculatesMetricsSafelyForEmptyAndPopulatedSprints() {
        clock = Clock.fixed(Instant.now(), ZoneOffset.UTC);
        TaskEventOutboxService outboxService = new TaskEventOutboxService(
                outboxEvents, clock, "neuroforge.task.events", 5);
        sprintService = new SprintService(sprints, projects, memberships, tasks, auditLogs, clock);
        taskService = new TaskService(
                tasks, history, sprintService, projects, memberships, users, outboxService, auditLogs, clock);
        dashboardService = new SprintDashboardService(sprintService, sprints, tasks, history, clock);
        LocalDate today = LocalDate.now(clock);
        SprintDto emptySprint = sprintService.create(admin, project.id, new CreateSprintRequest(
                "Empty Sprint", "No tasks yet", today.minusDays(3), today.plusDays(10)));

        SprintDashboardDto emptyDash = dashboardService.getDashboard(admin, emptySprint.id());
        assertEquals(0, emptyDash.totalTasks());
        assertEquals(0.0, emptyDash.completionPercentage());
        assertEquals(0, emptyDash.velocity());
        assertEquals(0, emptyDash.remainingStoryPoints());

        TaskDto t1 = taskService.create(pm, emptySprint.id(), new CreateTaskRequest(
                "Login page", "Auth", devMember.userId, TaskPriority.HIGH, 5));
        TaskDto t2 = taskService.create(pm, emptySprint.id(), new CreateTaskRequest(
                "Registration page", "Transfer", devMember.userId, TaskPriority.MEDIUM, 3));
        taskService.create(pm, emptySprint.id(), new CreateTaskRequest(
                "Database connection", "Flyway", null, TaskPriority.LOW, 2));

        taskService.updateStatus(devMember, t1.id(), new UpdateTaskStatusRequest(TaskStatus.DONE));
        taskService.updateStatus(devMember, t2.id(), new UpdateTaskStatusRequest(TaskStatus.IN_PROGRESS));

        // Complete another sprint to verify completedSprintsCount
        SprintDto oldSprint = sprintService.create(pm, project.id, new CreateSprintRequest(
                "Sprint 0", "Bootstrap", today.minusDays(25), today.minusDays(11)));
        sprintService.update(pm, oldSprint.id(), new UpdateSprintRequest(null, null, null, null, SprintStatus.COMPLETED));

        SprintDashboardDto populated = dashboardService.getDashboard(pm, emptySprint.id());
        assertEquals(3, populated.totalTasks());
        assertEquals(1, populated.todoTasks());
        assertEquals(1, populated.inProgressTasks());
        assertEquals(1, populated.completedTasks());
        assertEquals(2, populated.pendingTasks());
        assertEquals(10, populated.totalStoryPoints());
        assertEquals(5, populated.completedStoryPoints());
        assertEquals(5, populated.remainingStoryPoints());
        assertEquals(5, populated.velocity());
        assertEquals(33.3, populated.completionPercentage());
        assertEquals(50.0, populated.storyPointCompletionPercentage());
        assertEquals(1, populated.completedSprintsCount());
        assertTrue(!populated.burndown().isEmpty());
        assertEquals(5, populated.burndown().getLast().actualRemainingPoints());
    }

    private UserAccount saveUser(
            String userId, String subject, String name, String email, AppRole role, EmploymentStatus status) {
        UserAccount user = new UserAccount();
        user.userId = userId;
        user.keycloakSubject = subject;
        user.name = name;
        user.email = email;
        user.role = role;
        user.employmentStatus = status;
        user.credentialStatus = CredentialStatus.ACTIVE;
        return users.saveAndFlush(user);
    }

    private void addMember(Project project, UserAccount user) {
        ProjectMembership membership = new ProjectMembership();
        membership.project = project;
        membership.user = user;
        membership.assignmentStatus = "ACTIVE";
        memberships.saveAndFlush(membership);
    }
}
