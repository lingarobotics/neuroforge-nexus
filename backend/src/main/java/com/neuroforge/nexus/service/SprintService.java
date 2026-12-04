package com.neuroforge.nexus.service;

import com.neuroforge.nexus.api.Milestone2Models.CreateSprintRequest;
import com.neuroforge.nexus.api.Milestone2Models.SprintDto;
import com.neuroforge.nexus.api.Milestone2Models.UpdateSprintRequest;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.AuditLog;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.Sprint;
import com.neuroforge.nexus.domain.SprintStatus;
import com.neuroforge.nexus.domain.Task;
import com.neuroforge.nexus.domain.TaskStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.ProjectMembershipRepository;
import com.neuroforge.nexus.repository.ProjectRepository;
import com.neuroforge.nexus.repository.SprintRepository;
import com.neuroforge.nexus.repository.TaskRepository;
import java.time.Clock;
import java.time.LocalDate;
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
public class SprintService {
    private final SprintRepository sprints;
    private final ProjectRepository projects;
    private final ProjectMembershipRepository memberships;
    private final TaskRepository tasks;
    private final AuditLogRepository auditLogs;
    private final Clock clock;

    public SprintService(
            SprintRepository sprints,
            ProjectRepository projects,
            ProjectMembershipRepository memberships,
            TaskRepository tasks,
            AuditLogRepository auditLogs,
            Clock clock) {
        this.sprints = sprints;
        this.projects = projects;
        this.memberships = memberships;
        this.tasks = tasks;
        this.auditLogs = auditLogs;
        this.clock = clock;
    }

    @Transactional
    public SprintDto create(UserAccount actor, Long projectId, CreateSprintRequest request) {
        Project project = managedProject(actor, projectId);
        if ("ARCHIVED".equals(project.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot create a sprint for an archived project");
        }
        validateDates(request.startDate(), request.endDate());

        Sprint sprint = new Sprint();
        sprint.project = project;
        sprint.name = request.name().trim();
        sprint.goal = request.goal().trim();
        sprint.startDate = request.startDate();
        sprint.endDate = request.endDate();
        sprint.status = SprintStatus.ACTIVE;
        sprint.createdBy = actor;
        sprint = sprints.saveAndFlush(sprint);

        audit("SPRINT_CREATED", actor, sprint.id.toString(),
                Map.of("projectId", project.id, "name", sprint.name));
        return toDto(sprint);
    }

    @Transactional(readOnly = true)
    public List<SprintDto> listByProject(UserAccount actor, Long projectId, SprintStatus status) {
        Project project = getProject(projectId);
        if (!canAccessProject(actor, project)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this project");
        }
        List<Sprint> list = status == null
                ? sprints.findAllByProjectIdOrderByStartDateDescIdDesc(projectId)
                : sprints.findAllByProjectIdAndStatusOrderByStartDateDescIdDesc(projectId, status);
        return list.stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<SprintDto> listAccessibleByStatus(UserAccount actor, SprintStatus status) {
        List<Sprint> list = actor.role == AppRole.ADMIN
                ? sprints.findAllByStatusOrderByStartDateDescIdDesc(status)
                : sprints.findAccessibleByStatus(actor.id, status);
        return list.stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public SprintDto getById(UserAccount actor, Long sprintId) {
        Sprint sprint = getSprintEntity(sprintId);
        if (!canAccessProject(actor, sprint.project)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this sprint");
        }
        return toDto(sprint);
    }

    @Transactional
    public SprintDto update(UserAccount actor, Long sprintId, UpdateSprintRequest request) {
        Sprint sprint = getSprintEntity(sprintId);
        managedProject(actor, sprint.project.id);

        Map<String, Object> metadata = new LinkedHashMap<>();
        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sprint name cannot be blank");
            }
            sprint.name = request.name().trim();
            metadata.put("name", sprint.name);
        }
        if (request.goal() != null) {
            if (request.goal().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sprint goal cannot be blank");
            }
            sprint.goal = request.goal().trim();
            metadata.put("goalUpdated", true);
        }
        LocalDate nextStart = request.startDate() != null ? request.startDate() : sprint.startDate;
        LocalDate nextEnd = request.endDate() != null ? request.endDate() : sprint.endDate;
        validateDates(nextStart, nextEnd);
        sprint.startDate = nextStart;
        sprint.endDate = nextEnd;

        if (request.status() != null && request.status() != sprint.status) {
            metadata.put("previousStatus", sprint.status.name());
            metadata.put("newStatus", request.status().name());
            sprint.status = request.status();
            sprint.completedAt = request.status() == SprintStatus.COMPLETED
                    ? LocalDateTime.now(clock)
                    : null;
        }

        sprint = sprints.save(sprint);
        audit("SPRINT_UPDATED", actor, sprint.id.toString(), metadata);
        return toDto(sprint);
    }

    public Sprint getSprintEntity(Long sprintId) {
        return sprints.findById(sprintId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sprint not found"));
    }

    public boolean canAccessProject(UserAccount actor, Project project) {
        return actor.role == AppRole.ADMIN
                || project.owner.id.equals(actor.id)
                || memberships.existsByProjectIdAndUserIdAndEndedAtIsNull(project.id, actor.id);
    }

    public Project managedProject(UserAccount actor, Long projectId) {
        Project project = getProject(projectId);
        if (actor.role != AppRole.ADMIN
                && !(actor.role == AppRole.PROJECT_MANAGER && project.owner.id.equals(actor.id))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only administrators or the owning project manager can manage sprints for this project");
        }
        return project;
    }

    private Project getProject(Long projectId) {
        return projects.findById(projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found"));
    }

    private static void validateDates(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sprint start and end dates are required");
        }
        if (!endDate.isAfter(startDate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Sprint end date must be after the start date");
        }
    }

    private SprintDto toDto(Sprint sprint) {
        List<Task> sprintTasks = tasks.findAllBySprintIdOrderByIdAsc(sprint.id);
        long totalTasks = sprintTasks.size();
        long completedTasks = sprintTasks.stream().filter(t -> t.status == TaskStatus.DONE).count();
        int totalStoryPoints = sprintTasks.stream().mapToInt(t -> t.storyPoints).sum();
        int completedStoryPoints = sprintTasks.stream()
                .filter(t -> t.status == TaskStatus.DONE)
                .mapToInt(t -> t.storyPoints)
                .sum();
        double completionPercentage = totalTasks == 0
                ? 0.0
                : Math.round((completedTasks * 1000.0) / totalTasks) / 10.0;

        return new SprintDto(
                sprint.id,
                sprint.project.id,
                sprint.project.name,
                sprint.name,
                sprint.goal,
                sprint.startDate,
                sprint.endDate,
                sprint.status,
                sprint.createdBy.userId,
                sprint.createdBy.name,
                sprint.completedAt,
                sprint.createdAt,
                sprint.updatedAt,
                totalTasks,
                completedTasks,
                totalStoryPoints,
                completedStoryPoints,
                completionPercentage);
    }

    private void audit(String action, UserAccount actor, String targetId, Map<String, Object> metadata) {
        AuditLog log = new AuditLog();
        log.actor = actor;
        log.action = action;
        log.targetType = "SPRINT";
        log.targetId = targetId;
        log.correlationId = UUID.randomUUID().toString();
        log.metadata = metadata;
        auditLogs.save(log);
    }
}
