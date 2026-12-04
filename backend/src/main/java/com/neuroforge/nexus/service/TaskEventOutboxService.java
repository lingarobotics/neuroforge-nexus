package com.neuroforge.nexus.service;

import com.neuroforge.nexus.domain.KafkaEventType;
import com.neuroforge.nexus.domain.KafkaOutboxEvent;
import com.neuroforge.nexus.domain.KafkaOutboxStatus;
import com.neuroforge.nexus.domain.Task;
import com.neuroforge.nexus.repository.KafkaOutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class TaskEventOutboxService {
    private final KafkaOutboxEventRepository outboxEvents;
    private final Clock clock;
    private final String topic;
    private final int maxAttempts;

    public TaskEventOutboxService(
            KafkaOutboxEventRepository outboxEvents,
            Clock clock,
            @Value("${kafka.task-events.topic:neuroforge.task.events}") String topic,
            @Value("${kafka.task-events.max-attempts:5}") int maxAttempts) {
        this.outboxEvents = outboxEvents;
        this.clock = clock;
        this.topic = topic;
        this.maxAttempts = maxAttempts;
    }

    public KafkaOutboxEvent enqueueTaskEvent(KafkaEventType eventType, Task task) {
        String eventId = UUID.randomUUID().toString();
        Instant nowInstant = clock.instant();
        LocalDateTime now = LocalDateTime.now(clock);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId);
        payload.put("eventType", eventType.name());
        payload.put("taskId", task.id);
        payload.put("projectId", task.project.id);
        payload.put("sprintId", task.sprint.id);
        payload.put("taskStatus", task.status.name());
        payload.put("priority", task.priority.name());
        payload.put("storyPoints", task.storyPoints);
        if (task.assignee != null) {
            payload.put("assigneeUserId", task.assignee.userId);
        }
        payload.put("eventTimestamp", nowInstant.toString());

        KafkaOutboxEvent event = new KafkaOutboxEvent();
        event.eventId = eventId;
        event.eventType = eventType;
        event.topic = topic;
        event.eventKey = "task-" + task.id;
        event.taskId = task.id;
        event.projectId = task.project.id;
        event.sprintId = task.sprint.id;
        event.taskStatus = task.status;
        event.payload = payload;
        event.status = KafkaOutboxStatus.PENDING;
        event.attempts = 0;
        event.maxAttempts = maxAttempts;
        event.nextAttemptAt = now;
        return outboxEvents.save(event);
    }
}
