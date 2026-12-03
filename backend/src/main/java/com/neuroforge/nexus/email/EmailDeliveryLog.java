package com.neuroforge.nexus.email;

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
@Table(name = "email_delivery_logs")
public class EmailDeliveryLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "recipient_user_id")
    public Long recipientUserId;

    @Column(name = "recipient_email", nullable = false, length = 255)
    public String recipientEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "email_type", nullable = false, length = 50)
    public EmailType emailType;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false, length = 50)
    public EmailDeliveryStatus deliveryStatus = EmailDeliveryStatus.PENDING;

    @Column(nullable = false)
    public int attempts;

    @Column(name = "max_attempts", nullable = false)
    public int maxAttempts = 5;

    @Column(name = "last_attempt_at")
    public LocalDateTime lastAttemptAt;

    @Column(name = "sent_at")
    public LocalDateTime sentAt;

    @Column(name = "failure_reason", columnDefinition = "text")
    public String failureReason;

    @Column(name = "event_key", length = 160)
    public String eventKey;

    @Column(name = "provider_message_id", length = 255)
    public String providerMessageId;

    @Column(name = "locked_at")
    public LocalDateTime lockedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    public Map<String, Object> metadata;

    @Column(name = "initiated_by")
    public Long initiatedBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
