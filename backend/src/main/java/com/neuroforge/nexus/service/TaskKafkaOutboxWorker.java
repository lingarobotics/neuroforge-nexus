package com.neuroforge.nexus.service;

import com.neuroforge.nexus.domain.KafkaOutboxEvent;
import com.neuroforge.nexus.domain.KafkaOutboxStatus;
import com.neuroforge.nexus.repository.KafkaOutboxEventRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class TaskKafkaOutboxWorker {
    private static final Logger logger = LoggerFactory.getLogger(TaskKafkaOutboxWorker.class);

    private final KafkaOutboxEventRepository outboxEvents;
    private final ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider;
    private final Clock clock;
    private final boolean enabled;
    private final long claimTimeoutMinutes;
    private final long retryCooldownSeconds;
    private final TransactionTemplate transactions;

    public TaskKafkaOutboxWorker(
            KafkaOutboxEventRepository outboxEvents,
            ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider,
            Clock clock,
            @Value("${kafka.task-events.enabled:true}") boolean enabled,
            @Value("${kafka.task-events.claim-timeout-minutes:5}") long claimTimeoutMinutes,
            @Value("${kafka.task-events.retry-cooldown-seconds:30}") long retryCooldownSeconds,
            PlatformTransactionManager transactionManager) {
        this.outboxEvents = outboxEvents;
        this.kafkaTemplateProvider = kafkaTemplateProvider;
        this.clock = clock;
        this.enabled = enabled;
        this.claimTimeoutMinutes = claimTimeoutMinutes;
        this.retryCooldownSeconds = retryCooldownSeconds;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${kafka.task-events.poll-interval-ms:5000}")
    public void processPendingEvents() {
        if (!enabled) {
            return;
        }
        KafkaTemplate<String, String> kafkaTemplate = kafkaTemplateProvider.getIfAvailable();
        if (kafkaTemplate == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        transactions.executeWithoutResult(status -> outboxEvents.releaseStaleClaims(
                KafkaOutboxStatus.PROCESSING,
                KafkaOutboxStatus.PENDING,
                now.minusMinutes(claimTimeoutMinutes)));

        for (KafkaOutboxEvent candidate :
                outboxEvents.findTop20ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        KafkaOutboxStatus.PENDING, now)) {
            Integer claimed = transactions.execute(status -> outboxEvents.claimPending(
                    candidate.id,
                    KafkaOutboxStatus.PENDING,
                    KafkaOutboxStatus.PROCESSING,
                    "nexus-kafka-worker",
                    now));
            if (claimed == null || claimed == 0) {
                continue;
            }
            publishSingle(candidate.id, kafkaTemplate);
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
        }
    }

    public void publishSingle(Long outboxId, KafkaTemplate<String, String> kafkaTemplate) {
        KafkaOutboxEvent event = outboxEvents.findById(outboxId).orElse(null);
        if (event == null) {
            return;
        }
        LocalDateTime attemptTime = LocalDateTime.now(clock);
        try {
            String json = toJson(event.payload);
            kafkaTemplate.send(event.topic, event.eventKey, json).get(10, TimeUnit.SECONDS);
            transactions.executeWithoutResult(status -> {
                KafkaOutboxEvent current = outboxEvents.findById(outboxId).orElseThrow();
                current.status = KafkaOutboxStatus.PUBLISHED;
                current.attempts += 1;
                current.lastAttemptAt = attemptTime;
                current.publishedAt = attemptTime;
                current.lastError = null;
                current.lockedBy = null;
                current.lockedAt = null;
                outboxEvents.save(current);
            });
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            recordFailure(outboxId, event, attemptTime, exception);
        } catch (Exception exception) {
            recordFailure(outboxId, event, attemptTime, exception);
        }
    }

    private void recordFailure(Long outboxId, KafkaOutboxEvent event, LocalDateTime attemptTime, Exception exception) {
        logger.warn("Failed to publish Kafka task event eventId={} type={} taskId={}: {}",
                event.eventId, event.eventType, event.taskId, exception.getMessage());
        transactions.executeWithoutResult(status -> {
            KafkaOutboxEvent current = outboxEvents.findById(outboxId).orElseThrow();
            current.attempts += 1;
            current.lastAttemptAt = attemptTime;
            current.lastError = truncate(exception.getMessage(), 1000);
            current.lockedBy = null;
            current.lockedAt = null;
            if (current.attempts >= current.maxAttempts) {
                current.status = KafkaOutboxStatus.FAILED;
            } else {
                current.status = KafkaOutboxStatus.PENDING;
                current.nextAttemptAt = attemptTime.plusSeconds(retryCooldownSeconds);
            }
            outboxEvents.save(current);
        });
    }

    static String toJson(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return "{}";
        }
        return "{" + payload.entrySet().stream()
                .map(entry -> "\"" + escapeJson(entry.getKey()) + "\":" + formatJsonValue(entry.getValue()))
                .collect(Collectors.joining(",")) + "}";
    }

    private static String formatJsonValue(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        return "\"" + escapeJson(value.toString()) + "\"";
    }

    private static String escapeJson(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private static String truncate(String text, int maxLen) {
        if (text == null) {
            return "Unknown Kafka error";
        }
        return text.length() <= maxLen ? text : text.substring(0, maxLen);
    }
}
