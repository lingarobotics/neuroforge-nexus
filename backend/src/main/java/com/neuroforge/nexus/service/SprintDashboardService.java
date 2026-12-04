package com.neuroforge.nexus.service;

import com.neuroforge.nexus.api.Milestone2Models.BurndownPointDto;
import com.neuroforge.nexus.api.Milestone2Models.SprintDashboardDto;
import com.neuroforge.nexus.domain.Sprint;
import com.neuroforge.nexus.domain.SprintStatus;
import com.neuroforge.nexus.domain.Task;
import com.neuroforge.nexus.domain.TaskStatus;
import com.neuroforge.nexus.domain.TaskStatusHistory;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.SprintRepository;
import com.neuroforge.nexus.repository.TaskRepository;
import com.neuroforge.nexus.repository.TaskStatusHistoryRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SprintDashboardService {
    private static final String BURNDOWN_NOTE =
            "Burndown is computed from recorded task status transitions in task_status_history "
                    + "between the sprint start date and the current date (or sprint end date). "
                    + "Days with no transitions reflect the latest recorded status of tasks existing on that day.";

    private final SprintService sprintService;
    private final SprintRepository sprints;
    private final TaskRepository tasks;
    private final TaskStatusHistoryRepository history;
    private final Clock clock;

    public SprintDashboardService(
            SprintService sprintService,
            SprintRepository sprints,
            TaskRepository tasks,
            TaskStatusHistoryRepository history,
            Clock clock) {
        this.sprintService = sprintService;
        this.sprints = sprints;
        this.tasks = tasks;
        this.history = history;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SprintDashboardDto getDashboard(UserAccount actor, Long sprintId) {
        Sprint sprint = sprintService.getSprintEntity(sprintId);
        if (!sprintService.canAccessProject(actor, sprint.project)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this sprint dashboard");
        }

        List<Task> sprintTasks = tasks.findAllBySprintIdOrderByIdAsc(sprintId);
        long totalTasks = sprintTasks.size();
        long todoTasks = sprintTasks.stream().filter(t -> t.status == TaskStatus.TODO).count();
        long inProgressTasks = sprintTasks.stream().filter(t -> t.status == TaskStatus.IN_PROGRESS).count();
        long completedTasks = sprintTasks.stream().filter(t -> t.status == TaskStatus.DONE).count();
        long pendingTasks = totalTasks - completedTasks;

        int totalStoryPoints = sprintTasks.stream().mapToInt(t -> t.storyPoints).sum();
        int completedStoryPoints = sprintTasks.stream()
                .filter(t -> t.status == TaskStatus.DONE)
                .mapToInt(t -> t.storyPoints)
                .sum();
        int remainingStoryPoints = totalStoryPoints - completedStoryPoints;
        int velocity = completedStoryPoints;

        double completionPercentage = totalTasks == 0
                ? 0.0
                : Math.round((completedTasks * 1000.0) / totalTasks) / 10.0;
        double storyPointCompletionPercentage = totalStoryPoints == 0
                ? 0.0
                : Math.round((completedStoryPoints * 1000.0) / totalStoryPoints) / 10.0;

        long completedSprintsCount = sprints.countByProjectIdAndStatus(sprint.project.id, SprintStatus.COMPLETED);
        List<BurndownPointDto> burndown = computeBurndown(sprint, sprintTasks, totalStoryPoints);

        return new SprintDashboardDto(
                sprint.id,
                sprint.name,
                sprint.goal,
                sprint.project.id,
                sprint.project.name,
                sprint.status,
                sprint.startDate,
                sprint.endDate,
                totalTasks,
                todoTasks,
                inProgressTasks,
                completedTasks,
                pendingTasks,
                totalStoryPoints,
                completedStoryPoints,
                remainingStoryPoints,
                velocity,
                completionPercentage,
                storyPointCompletionPercentage,
                completedSprintsCount,
                burndown,
                BURNDOWN_NOTE);
    }

    private List<BurndownPointDto> computeBurndown(
            Sprint sprint, List<Task> sprintTasks, int totalStoryPoints) {
        LocalDate start = sprint.startDate;
        LocalDate end = sprint.endDate;
        LocalDate today = LocalDate.now(clock);
        LocalDate lastObservedDay = today.isBefore(end) ? today : end;
        if (lastObservedDay.isBefore(start)) {
            return List.of();
        }

        List<TaskStatusHistory> events = history.findAllBySprintIdOrderByChangedAtAscIdAsc(sprint.id);
        long totalDays = ChronoUnit.DAYS.between(start, end);
        List<BurndownPointDto> points = new ArrayList<>();

        Map<Long, TaskStatus> statusAsOfDay = new HashMap<>();
        int eventIndex = 0;

        for (LocalDate day = start; !day.isAfter(lastObservedDay); day = day.plusDays(1)) {
            LocalDateTime endOfDay = day.plusDays(1).atStartOfDay().minusNanos(1);
            while (eventIndex < events.size() && !events.get(eventIndex).changedAt.isAfter(endOfDay)) {
                TaskStatusHistory event = events.get(eventIndex);
                statusAsOfDay.put(event.task.id, event.newStatus);
                eventIndex++;
            }

            int actualRemaining = 0;
            for (Task task : sprintTasks) {
                if (task.createdAt != null && task.createdAt.isAfter(endOfDay)) {
                    continue;
                }
                TaskStatus statusOnDay = statusAsOfDay.getOrDefault(task.id, task.status);
                if (statusOnDay != TaskStatus.DONE) {
                    actualRemaining += task.storyPoints;
                }
            }

            long elapsedDays = ChronoUnit.DAYS.between(start, day);
            double idealRemaining = totalDays <= 0
                    ? 0.0
                    : Math.round(totalStoryPoints * (1.0 - ((double) elapsedDays / totalDays)) * 10.0) / 10.0;
            if (idealRemaining < 0.0) {
                idealRemaining = 0.0;
            }

            points.add(new BurndownPointDto(day, idealRemaining, actualRemaining));
        }

        return points;
    }
}
