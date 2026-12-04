package com.neuroforge.nexus.api;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.api.Milestone2Models.AssignTaskRequest;
import com.neuroforge.nexus.api.Milestone2Models.CreateTaskRequest;
import com.neuroforge.nexus.api.Milestone2Models.KanbanBoardDto;
import com.neuroforge.nexus.api.Milestone2Models.TaskDto;
import com.neuroforge.nexus.api.Milestone2Models.UpdateTaskRequest;
import com.neuroforge.nexus.api.Milestone2Models.UpdateTaskStatusRequest;
import com.neuroforge.nexus.domain.TaskPriority;
import com.neuroforge.nexus.domain.TaskStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import com.neuroforge.nexus.service.TaskService;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class TaskController {
    private final TaskService tasks;
    private final AccessService access;

    public TaskController(TaskService tasks, AccessService access) {
        this.tasks = tasks;
        this.access = access;
    }

    @PostMapping("/sprints/{sprintId}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@accessService.hasAnyRole(authentication, 'ADMIN', 'PROJECT_MANAGER')")
    public ApiResponse<TaskDto> createTask(
            Authentication authentication,
            @PathVariable Long sprintId,
            @Valid @RequestBody CreateTaskRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Task created", tasks.create(actor, sprintId, request));
    }

    @GetMapping("/sprints/{sprintId}/tasks")
    public ApiResponse<List<TaskDto>> listSprintTasks(
            Authentication authentication,
            @PathVariable Long sprintId,
            @RequestParam(required = false) TaskStatus status,
            @RequestParam(required = false) TaskPriority priority,
            @RequestParam(required = false) String assigneeUserId) {
        UserAccount actor = activeUser(authentication);
        return response("Sprint tasks", tasks.listBySprint(actor, sprintId, status, priority, assigneeUserId));
    }

    @GetMapping("/projects/{projectId}/tasks")
    public ApiResponse<List<TaskDto>> listProjectTasks(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("Project tasks", tasks.listByProject(actor, projectId));
    }

    @GetMapping("/tasks/my")
    public ApiResponse<List<TaskDto>> listMyTasks(Authentication authentication) {
        UserAccount actor = activeUser(authentication);
        return response("Assigned tasks", tasks.listMyTasks(actor));
    }

    @GetMapping("/tasks/{taskId}")
    public ApiResponse<TaskDto> getTask(Authentication authentication, @PathVariable Long taskId) {
        UserAccount actor = activeUser(authentication);
        return response("Task details", tasks.getById(actor, taskId));
    }

    @PatchMapping("/tasks/{taskId}")
    @PreAuthorize("@accessService.hasAnyRole(authentication, 'ADMIN', 'PROJECT_MANAGER')")
    public ApiResponse<TaskDto> updateTask(
            Authentication authentication,
            @PathVariable Long taskId,
            @Valid @RequestBody UpdateTaskRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Task updated", tasks.update(actor, taskId, request));
    }

    @PatchMapping("/tasks/{taskId}/assign")
    @PreAuthorize("@accessService.hasAnyRole(authentication, 'ADMIN', 'PROJECT_MANAGER')")
    public ApiResponse<TaskDto> assignTask(
            Authentication authentication,
            @PathVariable Long taskId,
            @RequestBody(required = false) AssignTaskRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Task assignment updated", tasks.assign(actor, taskId, request));
    }

    @PatchMapping("/tasks/{taskId}/status")
    public ApiResponse<TaskDto> updateTaskStatus(
            Authentication authentication,
            @PathVariable Long taskId,
            @Valid @RequestBody UpdateTaskStatusRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Task status updated", tasks.updateStatus(actor, taskId, request));
    }

    @GetMapping("/sprints/{sprintId}/kanban")
    public ApiResponse<KanbanBoardDto> getKanbanBoard(
            Authentication authentication,
            @PathVariable Long sprintId) {
        UserAccount actor = activeUser(authentication);
        return response("Kanban board", tasks.getKanban(actor, sprintId));
    }

    private UserAccount activeUser(Authentication authentication) {
        return access.currentUser(authentication)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No active employee account is associated with this Keycloak identity"));
    }

    private static <T> ApiResponse<T> response(String message, T data) {
        return new ApiResponse<>(true, message, data, Instant.now().toString(), UUID.randomUUID().toString());
    }
}
