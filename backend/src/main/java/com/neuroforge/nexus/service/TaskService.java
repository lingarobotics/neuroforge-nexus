package com.neuroforge.nexus.service;

import com.neuroforge.nexus.api.Milestone2Models.AssignTaskRequest;
import com.neuroforge.nexus.api.Milestone2Models.CreateTaskRequest;
import com.neuroforge.nexus.api.Milestone2Models.KanbanBoardDto;
import com.neuroforge.nexus.api.Milestone2Models.TaskDto;
import com.neuroforge.nexus.api.Milestone2Models.UpdateTaskRequest;
import com.neuroforge.nexus.api.Milestone2Models.UpdateTaskStatusRequest;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.AuditLog;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.KafkaEventType;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.Sprint;
import com.neuroforge.nexus.domain.SprintStatus;
import com.neuroforge.nexus.domain.Task;
import com.neuroforge.nexus.domain.TaskPriority;
import com.neuroforge.nexus.domain.TaskStatus;
import com.neuroforge.nexus.domain.TaskStatusHistory;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.ProjectMembershipRepository;
import com.neuroforge.nexus.repository.ProjectRepository;
import com.neuroforge.nexus.repository.TaskRepository;
import com.neuroforge.nexus.repository.TaskStatusHistoryRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TaskService {
    private final TaskRepository tasks;
    private final TaskStatusHistoryRepository history;
    private final SprintService sprintService;
    private final ProjectRepository projects;
    private final ProjectMembershipRepository memberships;
    private final UserRepository users;
    private final TaskEventOutboxService eventOutbox;
    private final AuditLogRepository auditLogs;
    private final Clock clock;

    public TaskService(
            TaskRepository tasks,
            TaskStatusHistoryRepository history,
            SprintService sprintService,
            ProjectRepository projects,
            ProjectMembershipRepository memberships,
            UserRepository users,
            TaskEventOutboxService eventOutbox,
            AuditLogRepository auditLogs,
            Clock clock) {
        this.tasks = tasks;
        this.history = history;
        this.sprintService = sprintService;
        this.projects = projects;
        this.memberships = memberships;
        this.users = users;
        this.eventOutbox = eventOutbox;
        this.auditLogs = auditLogs;
        this.clock = clock;
    }

    @Transactional
    public TaskDto create(UserAccount actor, Long sprintId, CreateTaskRequest request) {
        Sprint sprint = sprintService.getSprintEntity(sprintId);
        sprintService.managedProject(actor, sprint.project.id);
        ensureSprintMutable(sprint);

        UserAccount assignee = resolveOptionalAssignee(sprint.project, request.assigneeUserId());

        Task task = new Task();
        task.project = sprint.project;
        task.sprint = sprint;
        task.title = request.title().trim();
        task.description = request.description() == null ? null : request.description().trim();
        task.assignee = assignee;
        task.createdBy = actor;
        task.priority = request.priority();
        task.status = TaskStatus.TODO;
        task.storyPoints = request.storyPoints();
        task.createdAt = LocalDateTime.now(clock);

        task = tasks.saveAndFlush(task);

        recordHistory(task, null, TaskStatus.TODO, actor);
        eventOutbox.enqueueTaskEvent(KafkaEventType.TaskCreated, task);
        audit("TASK_CREATED", actor, task.id.toString(),
                Map.of("sprintId", sprint.id, "projectId", sprint.project.id, "storyPoints", task.storyPoints));
        return toDto(task);
    }

    @Transactional(readOnly = true)
    public List<TaskDto> listBySprint(
            UserAccount actor,
            Long sprintId,
            TaskStatus status,
            TaskPriority priority,
            String assigneeUserId) {
        Sprint sprint = sprintService.getSprintEntity(sprintId);
        if (!sprintService.canAccessProject(actor, sprint.project)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this sprint");
        }
        String normalizedAssignee = (assigneeUserId == null || assigneeUserId.isBlank()) ? null : assigneeUserId.trim();
        return tasks.findFilteredBySprint(sprintId, status, priority, normalizedAssignee).stream()
                .map(TaskService::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TaskDto> listByProject(UserAccount actor, Long projectId) {
        Project project = projects.findById(projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found"));
        if (!sprintService.canAccessProject(actor, project)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this project");
        }
        return tasks.findAllByProjectIdOrderByIdAsc(projectId).stream().map(TaskService::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<TaskDto> listMyTasks(UserAccount actor) {
        return tasks.findAllByAssigneeIdOrderByIdDesc(actor.id).stream()
                .filter(task -> sprintService.canAccessProject(actor, task.project))
                .map(TaskService::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public TaskDto getById(UserAccount actor, Long taskId) {
        Task task = getTaskEntity(taskId);
        if (!sprintService.canAccessProject(actor, task.project)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this task");
        }
        return toDto(task);
    }

    @Transactional(readOnly = true)
    public KanbanBoardDto getKanban(UserAccount actor, Long sprintId) {
        Sprint sprint = sprintService.getSprintEntity(sprintId);
        if (!sprintService.canAccessProject(actor, sprint.project)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this sprint");
        }
        List<TaskDto> all = tasks.findAllBySprintIdOrderByIdAsc(sprintId).stream()
                .map(TaskService::toDto)
                .toList();
        return new KanbanBoardDto(
                sprint.id,
                sprint.name,
                sprint.project.id,
                sprint.project.name,
                sprint.status,
                all.stream().filter(t -> t.status() == TaskStatus.TODO).toList(),
                all.stream().filter(t -> t.status() == TaskStatus.IN_PROGRESS).toList(),
                all.stream().filter(t -> t.status() == TaskStatus.DONE).toList());
    }

    @Transactional
    public TaskDto update(UserAccount actor, Long taskId, UpdateTaskRequest request) {
        Task task = getTaskEntity(taskId);
        sprintService.managedProject(actor, task.project.id);
        ensureSprintMutable(task.sprint);

        Map<String, Object> metadata = new LinkedHashMap<>();
        if (request.title() != null) {
            if (request.title().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Task title cannot be blank");
            }
            task.title = request.title().trim();
            metadata.put("title", task.title);
        }
        if (request.description() != null) {
            task.description = request.description().trim();
            metadata.put("descriptionUpdated", true);
        }
        if (request.priority() != null) {
            task.priority = request.priority();
            metadata.put("priority", task.priority.name());
        }
        if (request.storyPoints() != null) {
            task.storyPoints = request.storyPoints();
            metadata.put("storyPoints", task.storyPoints);
        }
        if (request.clearAssignee()) {
            task.assignee = null;
            metadata.put("assigneeCleared", true);
        } else if (request.assigneeUserId() != null) {
            task.assignee = resolveOptionalAssignee(task.project, request.assigneeUserId());
            metadata.put("assigneeUserId", task.assignee != null ? task.assignee.userId : null);
        }

        TaskStatus previousStatus = task.status;
        if (request.status() != null && request.status() != task.status) {
            applyStatusTransition(task, request.status(), actor);
            metadata.put("previousStatus", previousStatus.name());
            metadata.put("newStatus", task.status.name());
        }

        task = tasks.saveAndFlush(task);
        KafkaEventType eventType = (previousStatus != TaskStatus.DONE && task.status == TaskStatus.DONE)
                ? KafkaEventType.TaskCompleted
                : KafkaEventType.TaskUpdated;
        eventOutbox.enqueueTaskEvent(eventType, task);
        audit("TASK_UPDATED", actor, task.id.toString(), metadata);
        return toDto(task);
    }

    @Transactional
    public TaskDto assign(UserAccount actor, Long taskId, AssignTaskRequest request) {
        Task task = getTaskEntity(taskId);
        sprintService.managedProject(actor, task.project.id);
        ensureSprintMutable(task.sprint);

        task.assignee = resolveOptionalAssignee(task.project, request == null ? null : request.assigneeUserId());
        task = tasks.saveAndFlush(task);
        eventOutbox.enqueueTaskEvent(KafkaEventType.TaskUpdated, task);
        audit("TASK_ASSIGNED", actor, task.id.toString(),
                Map.of("assigneeUserId", task.assignee == null ? "UNASSIGNED" : task.assignee.userId));
        return toDto(task);
    }

    @Transactional
    public TaskDto updateStatus(UserAccount actor, Long taskId, UpdateTaskStatusRequest request) {
        Task task = getTaskEntity(taskId);
        if (!canUpdateStatus(actor, task)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only administrators, the owning project manager, or the assigned project member can update task status");
        }
        ensureSprintMutable(task.sprint);

        TaskStatus previousStatus = task.status;
        if (previousStatus == request.status()) {
            return toDto(task);
        }

        applyStatusTransition(task, request.status(), actor);
        task = tasks.saveAndFlush(task);

        KafkaEventType eventType = task.status == TaskStatus.DONE
                ? KafkaEventType.TaskCompleted
                : KafkaEventType.TaskUpdated;
        eventOutbox.enqueueTaskEvent(eventType, task);
        audit("TASK_STATUS_UPDATED", actor, task.id.toString(),
                Map.of("previousStatus", previousStatus.name(), "newStatus", task.status.name()));
        return toDto(task);
    }

    private void applyStatusTransition(Task task, TaskStatus nextStatus, UserAccount actor) {
        TaskStatus previousStatus = task.status;
        task.status = nextStatus;
        task.completedAt = nextStatus == TaskStatus.DONE ? LocalDateTime.now(clock) : null;
        recordHistory(task, previousStatus, nextStatus, actor);
    }

    private void recordHistory(Task task, TaskStatus previousStatus, TaskStatus newStatus, UserAccount actor) {
        TaskStatusHistory entry = new TaskStatusHistory();
        entry.task = task;
        entry.sprint = task.sprint;
        entry.previousStatus = previousStatus;
        entry.newStatus = newStatus;
        entry.storyPoints = task.storyPoints;
        entry.changedBy = actor;
        history.save(entry);
    }

    private boolean canUpdateStatus(UserAccount actor, Task task) {
        if (actor.role == AppRole.ADMIN) {
            return true;
        }
        if (actor.role == AppRole.PROJECT_MANAGER && task.project.owner.id.equals(actor.id)) {
            return true;
        }
        return task.assignee != null
                && task.assignee.id.equals(actor.id)
                && memberships.existsByProjectIdAndUserIdAndEndedAtIsNull(task.project.id, actor.id);
    }

    private UserAccount resolveOptionalAssignee(Project project, String assigneeUserId) {
        if (assigneeUserId == null || assigneeUserId.isBlank()) {
            return null;
        }
        UserAccount candidate = users.findByUserId(assigneeUserId.trim())
                .filter(user -> user.employmentStatus != EmploymentStatus.TERMINATED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No active or notice-period employee exists with the supplied assignee user ID"));
        if (!memberships.existsByProjectIdAndUserIdAndEndedAtIsNull(project.id, candidate.id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Task assignee must be an active member of the project team");
        }
        return candidate;
    }

    private static void ensureSprintMutable(Sprint sprint) {
        if ("ARCHIVED".equals(sprint.project.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot modify tasks in an archived project");
        }
        if (sprint.status == SprintStatus.COMPLETED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot modify tasks in a completed sprint");
        }
    }

    private Task getTaskEntity(Long taskId) {
        return tasks.findById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
    }

    private void audit(String action, UserAccount actor, String targetId, Map<String, Object> metadata) {
        AuditLog log = new AuditLog();
        log.actor = actor;
        log.action = action;
        log.targetType = "TASK";
        log.targetId = targetId;
        log.correlationId = UUID.randomUUID().toString();
        log.metadata = metadata;
        auditLogs.save(log);
    }

    public static TaskDto toDto(Task task) {
        return new TaskDto(
                task.id,
                task.project.id,
                task.project.name,
                task.sprint.id,
                task.sprint.name,
                task.title,
                task.description,
                task.assignee == null ? null : task.assignee.userId,
                task.assignee == null ? null : task.assignee.name,
                task.createdBy.userId,
                task.createdBy.name,
                task.priority,
                task.status,
                task.storyPoints,
                task.completedAt,
                task.createdAt,
                task.updatedAt);
    }
}
