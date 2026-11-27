package com.neuroforge.nexus.service;

import com.neuroforge.nexus.api.ApiModels.AssignMemberRequest;
import com.neuroforge.nexus.api.ApiModels.CreateProjectRequest;
import com.neuroforge.nexus.api.ApiModels.ProjectDto;
import com.neuroforge.nexus.api.ApiModels.ProjectMemberDto;
import com.neuroforge.nexus.api.ApiModels.UpdateProjectRequest;
import com.neuroforge.nexus.domain.AuditLog;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.ProjectMembership;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.ProjectMembershipRepository;
import com.neuroforge.nexus.repository.ProjectRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ProjectService {
    private final ProjectRepository projects;
    private final ProjectMembershipRepository memberships;
    private final UserRepository users;
    private final AuditLogRepository auditLogs;

    public ProjectService(
            ProjectRepository projects,
            ProjectMembershipRepository memberships,
            UserRepository users,
            AuditLogRepository auditLogs) {
        this.projects = projects;
        this.memberships = memberships;
        this.users = users;
        this.auditLogs = auditLogs;
    }

    @Transactional(readOnly = true)
    public List<ProjectDto> list(UserAccount actor) {
        if (actor.role == com.neuroforge.nexus.domain.AppRole.ADMIN
                || actor.role == com.neuroforge.nexus.domain.AppRole.PROJECT_MANAGER) {
            return projects.findAllByOrderByIdAsc().stream().map(ProjectService::toDto).toList();
        }
        return memberships.findAllByUserIdAndEndedAtIsNull(actor.id).stream()
                .map(membership -> membership.project).distinct().map(ProjectService::toDto).toList();
    }

    @Transactional
    public ProjectDto create(UserAccount actor, CreateProjectRequest request) {
        Project project = new Project();
        project.name = request.name().trim();
        project.description = request.description();
        project.owner = actor;
        project = projects.saveAndFlush(project);

        ProjectMembership ownerMembership = new ProjectMembership();
        ownerMembership.project = project;
        ownerMembership.user = actor;
        memberships.save(ownerMembership);
        audit("PROJECT_CREATED", actor, project.id.toString());
        return toDto(project);
    }

    @Transactional
    public ProjectDto update(UserAccount actor, Long projectId, UpdateProjectRequest request) {
        Project project = managedProject(actor, projectId);
        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Project name cannot be blank");
            }
            project.name = request.name().trim();
        }
        if (request.description() != null) {
            project.description = request.description();
        }
        if (request.status() != null) {
            if (!List.of("ACTIVE", "ARCHIVED").contains(request.status())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Project status must be ACTIVE or ARCHIVED");
            }
            project.status = request.status();
        }
        project = projects.save(project);
        audit("PROJECT_UPDATED", actor, project.id.toString());
        return toDto(project);
    }

    @Transactional(readOnly = true)
    public List<ProjectMemberDto> members(UserAccount actor, Long projectId) {
        Project project = getProject(projectId);
        boolean maySeeRoster = actor.role == com.neuroforge.nexus.domain.AppRole.ADMIN
                || project.owner.id.equals(actor.id)
                || memberships.existsByProjectIdAndUserIdAndEndedAtIsNull(projectId, actor.id);
        if (!maySeeRoster) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not a member of this project");
        }
        return memberships.findAllByProjectIdAndEndedAtIsNullOrderByAssignedAtAsc(projectId).stream()
                .map(ProjectService::toMemberDto).toList();
    }

    @Transactional
    public ProjectMemberDto assign(UserAccount actor, Long projectId, AssignMemberRequest request) {
        Project project = managedProject(actor, projectId);
        UserAccount member = users.findByUserId(request.userId())
                .filter(user -> user.employmentStatus == EmploymentStatus.ACTIVE)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No active employee exists with the supplied user ID"));
        if (memberships.existsByProjectIdAndUserIdAndEndedAtIsNull(projectId, member.id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Employee is already an active project member");
        }

        ProjectMembership membership = new ProjectMembership();
        membership.project = project;
        membership.user = member;
        try {
            ProjectMembership saved = memberships.saveAndFlush(membership);
            audit("PROJECT_MEMBER_ASSIGNED", actor, projectId + ":" + member.userId);
            return toMemberDto(saved);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Employee is already an active project member", exception);
        }
    }

    @Transactional
    public void endMembership(UserAccount actor, Long projectId, String userId) {
        managedProject(actor, projectId);
        UserAccount member = users.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
        ProjectMembership membership = memberships.findByProjectIdAndUserIdAndEndedAtIsNull(projectId, member.id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Active project membership not found"));
        membership.assignmentStatus = "ENDED";
        membership.endedAt = LocalDateTime.now();
        memberships.save(membership);
        audit("PROJECT_MEMBER_REMOVED", actor, projectId + ":" + member.userId);
    }

    private Project managedProject(UserAccount actor, Long projectId) {
        Project project = getProject(projectId);
        if (actor.role != com.neuroforge.nexus.domain.AppRole.ADMIN && !project.owner.id.equals(actor.id)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Project managers can manage only projects they own");
        }
        return project;
    }

    private Project getProject(Long projectId) {
        return projects.findById(projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found"));
    }

    private void audit(String action, UserAccount actor, String targetId) {
        AuditLog log = new AuditLog();
        log.actor = actor;
        log.action = action;
        log.targetType = "PROJECT";
        log.targetId = targetId;
        auditLogs.save(log);
    }

    private static ProjectDto toDto(Project project) {
        return new ProjectDto(project.id, project.name, project.description, project.status,
                project.owner.userId, project.owner.name, project.createdAt, project.updatedAt);
    }

    private static ProjectMemberDto toMemberDto(ProjectMembership membership) {
        return new ProjectMemberDto(
                membership.user.userId,
                membership.user.name,
                membership.user.email,
                membership.user.role,
                membership.assignedAt,
                membership.endedAt,
                membership.assignmentStatus);
    }
}
