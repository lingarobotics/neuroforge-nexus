package com.neuroforge.nexus.api;

import com.neuroforge.nexus.domain.SprintStatus;
import com.neuroforge.nexus.domain.TaskPriority;
import com.neuroforge.nexus.domain.TaskStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class Milestone2Models {
    private Milestone2Models() {
    }

    public record CreateSprintRequest(
            @NotBlank(message = "Sprint name is required")
            @Size(max = 200, message = "Sprint name must not exceed 200 characters")
            String name,
            @NotBlank(message = "Sprint goal is required")
            @Size(max = 2000, message = "Sprint goal must not exceed 2000 characters")
            String goal,
            @NotNull(message = "Start date is required")
            LocalDate startDate,
            @NotNull(message = "End date is required")
            LocalDate endDate) {
    }

    public record UpdateSprintRequest(
            @Size(max = 200, message = "Sprint name must not exceed 200 characters")
            String name,
            @Size(max = 2000, message = "Sprint goal must not exceed 2000 characters")
            String goal,
            LocalDate startDate,
            LocalDate endDate,
            SprintStatus status) {
    }

    public record SprintDto(
            Long id,
            Long projectId,
            String projectName,
            String name,
            String goal,
            LocalDate startDate,
            LocalDate endDate,
            SprintStatus status,
            String createdByUserId,
            String createdByName,
            LocalDateTime completedAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            long totalTasks,
            long completedTasks,
            int totalStoryPoints,
            int completedStoryPoints,
            double completionPercentage) {
    }

    public record CreateTaskRequest(
            @NotBlank(message = "Task title is required")
            @Size(max = 200, message = "Task title must not exceed 200 characters")
            String title,
            @Size(max = 5000, message = "Task description must not exceed 5000 characters")
            String description,
            String assigneeUserId,
            @NotNull(message = "Task priority is required")
            TaskPriority priority,
            @NotNull(message = "Story points are required")
            @Min(value = 1, message = "Story points must be at least 1")
            @Max(value = 100, message = "Story points must not exceed 100")
            Integer storyPoints) {
    }

    public record UpdateTaskRequest(
            @Size(max = 200, message = "Task title must not exceed 200 characters")
            String title,
            @Size(max = 5000, message = "Task description must not exceed 5000 characters")
            String description,
            String assigneeUserId,
            boolean clearAssignee,
            TaskPriority priority,
            TaskStatus status,
            @Min(value = 1, message = "Story points must be at least 1")
            @Max(value = 100, message = "Story points must not exceed 100")
            Integer storyPoints) {
    }

    public record AssignTaskRequest(String assigneeUserId) {
    }

    public record UpdateTaskStatusRequest(
            @NotNull(message = "Task status is required")
            TaskStatus status) {
    }

    public record TaskDto(
            Long id,
            Long projectId,
            String projectName,
            Long sprintId,
            String sprintName,
            String title,
            String description,
            String assigneeUserId,
            String assigneeName,
            String createdByUserId,
            String createdByName,
            TaskPriority priority,
            TaskStatus status,
            Integer storyPoints,
            LocalDateTime completedAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
    }

    public record KanbanBoardDto(
            Long sprintId,
            String sprintName,
            Long projectId,
            String projectName,
            SprintStatus sprintStatus,
            List<TaskDto> todo,
            List<TaskDto> inProgress,
            List<TaskDto> done) {
    }

    public record BurndownPointDto(
            LocalDate date,
            double idealRemainingPoints,
            int actualRemainingPoints) {
    }

    public record SprintDashboardDto(
            Long sprintId,
            String sprintName,
            String sprintGoal,
            Long projectId,
            String projectName,
            SprintStatus status,
            LocalDate startDate,
            LocalDate endDate,
            long totalTasks,
            long todoTasks,
            long inProgressTasks,
            long completedTasks,
            long pendingTasks,
            int totalStoryPoints,
            int completedStoryPoints,
            int remainingStoryPoints,
            int velocity,
            double completionPercentage,
            double storyPointCompletionPercentage,
            long completedSprintsCount,
            List<BurndownPointDto> burndown,
            String burndownNote) {
    }
}
