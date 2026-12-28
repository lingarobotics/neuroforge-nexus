package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.domain.KafkaEventType;
import com.neuroforge.nexus.domain.KafkaOutboxEvent;
import com.neuroforge.nexus.domain.KafkaOutboxStatus;
import com.neuroforge.nexus.domain.TaskStatus;
import com.neuroforge.nexus.repository.KafkaOutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.PlatformTransactionManager;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=PUBLIC",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.url=jdbc:h2:mem:kafka-outbox-worker;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class TaskKafkaOutboxWorkerTest {
    @Autowired private KafkaOutboxEventRepository outboxEvents;
    @Autowired private PlatformTransactionManager transactionManager;

    private Clock clock;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC);
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesEventSuccessfullyAndMarksPublished() {
        KafkaOutboxEvent saved = createOutboxEvent("evt-success-1", 2);

        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        ObjectProvider<KafkaTemplate<String, String>> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(kafkaTemplate);

        TaskKafkaOutboxWorker worker = new TaskKafkaOutboxWorker(
                outboxEvents, provider, clock, true, 5, 30, transactionManager);
        worker.processPendingEvents();

        KafkaOutboxEvent updated = outboxEvents.findById(saved.id).orElseThrow();
        assertEquals(KafkaOutboxStatus.PUBLISHED, updated.status);
        assertEquals(1, updated.attempts);
        assertNotNull(updated.publishedAt);
        assertNull(updated.lastError);
    }

    @Test
    @SuppressWarnings("unchecked")
    void handlesKafkaFailureWithRetryAndTransitionsToFailedAfterMaxAttempts() {
        KafkaOutboxEvent saved = createOutboxEvent("evt-fail-1", 1);

        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        CompletableFuture<SendResult<String, String>> failedFuture = new CompletableFuture<>();
        failedFuture.completeExceptionally(new RuntimeException("Kafka broker unreachable"));
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenReturn(failedFuture);

        ObjectProvider<KafkaTemplate<String, String>> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(kafkaTemplate);

        TaskKafkaOutboxWorker worker = new TaskKafkaOutboxWorker(
                outboxEvents, provider, clock, true, 5, 30, transactionManager);
        worker.processPendingEvents();

        KafkaOutboxEvent updated = outboxEvents.findById(saved.id).orElseThrow();
        assertEquals(KafkaOutboxStatus.FAILED, updated.status);
        assertEquals(1, updated.attempts);
        assertNotNull(updated.lastError);
    }

    @Test
    @SuppressWarnings("unchecked")
    void interruptionRestoresFlagAndDoesNotMarkEventPublished() {
        KafkaOutboxEvent saved = createOutboxEvent("evt-interrupted-1", 2);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        CompletableFuture<SendResult<String, String>> interrupted = new CompletableFuture<>() {
            @Override
            public SendResult<String, String> get(long timeout, TimeUnit unit) throws InterruptedException {
                throw new InterruptedException("shutdown");
            }
        };
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenReturn(interrupted);
        ObjectProvider<KafkaTemplate<String, String>> provider = mock(ObjectProvider.class);
        TaskKafkaOutboxWorker worker = new TaskKafkaOutboxWorker(
                outboxEvents, provider, clock, true, 5, 30, transactionManager);
        try {
            worker.publishSingle(saved.id, kafkaTemplate);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        KafkaOutboxEvent updated = outboxEvents.findById(saved.id).orElseThrow();
        assertEquals(KafkaOutboxStatus.PENDING, updated.status);
        assertEquals(1, updated.attempts);
        assertNull(updated.publishedAt);
    }

    private KafkaOutboxEvent createOutboxEvent(String eventId, int maxAttempts) {
        KafkaOutboxEvent event = new KafkaOutboxEvent();
        event.eventId = eventId;
        event.eventType = KafkaEventType.TaskCreated;
        event.topic = "neuroforge.task.events";
        event.eventKey = "task-1";
        event.taskId = 1L;
        event.projectId = 1L;
        event.sprintId = 1L;
        event.taskStatus = TaskStatus.TODO;
        event.payload = Map.of("eventId", eventId, "eventType", "TaskCreated", "taskId", 1L);
        event.status = KafkaOutboxStatus.PENDING;
        event.attempts = 0;
        event.maxAttempts = maxAttempts;
        event.nextAttemptAt = LocalDateTime.now(clock).minusSeconds(5);
        return outboxEvents.saveAndFlush(event);
    }
}
