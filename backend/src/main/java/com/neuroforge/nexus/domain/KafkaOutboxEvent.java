package com.neuroforge.nexus.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "kafka_outbox_events")
public class KafkaOutboxEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "event_id", nullable = false, unique = true, length = 64)
    public String eventId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 64)
    public KafkaEventType eventType;

    @Column(nullable = false, length = 128)
    public String topic;

    @Column(name = "event_key", nullable = false, length = 64)
    public String eventKey;

    @Column(name = "task_id", nullable = false)
    public Long taskId;

    @Column(name = "project_id", nullable = false)
    public Long projectId;

    @Column(name = "sprint_id", nullable = false)
    public Long sprintId;

    @Enumerated(EnumType.STRING)
    @Column(name = "task_status", nullable = false, length = 30)
    public TaskStatus taskStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    public Map<String, Object> payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    public KafkaOutboxStatus status = KafkaOutboxStatus.PENDING;

    @Column(nullable = false)
    public int attempts = 0;

    @Column(name = "max_attempts", nullable = false)
    public int maxAttempts = 5;

    @Column(name = "next_attempt_at", nullable = false)
    public LocalDateTime nextAttemptAt = LocalDateTime.now();

    @Column(name = "locked_by", length = 128)
    public String lockedBy;

    @Column(name = "locked_at")
    public LocalDateTime lockedAt;

    @Column(name = "last_attempt_at")
    public LocalDateTime lastAttemptAt;

    @Column(name = "published_at")
    public LocalDateTime publishedAt;

    @Column(name = "last_error", columnDefinition = "text")
    public String lastError;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
