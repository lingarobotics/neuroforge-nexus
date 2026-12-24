package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.cicd.domain.CicdEnums.WebhookProcessingStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.WebhookProviderType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "cicd_webhook_events", uniqueConstraints = {
        @UniqueConstraint(name = "uq_cicd_webhook_delivery", columnNames = {"provider_type", "delivery_id"})
})
public class CicdWebhookEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_type", nullable = false, length = 30)
    public WebhookProviderType providerType;

    @Column(name = "delivery_id", nullable = false, length = 255)
    public String deliveryId;

    @Column(name = "event_type", nullable = false, length = 100)
    public String eventType;

    @Column(name = "signature_valid", nullable = false)
    public boolean signatureValid;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_status", nullable = false, length = 40)
    public WebhookProcessingStatus processingStatus = WebhookProcessingStatus.RECEIVED;

    @Column(name = "correlation_uuid", length = 64)
    public String correlationUuid;

    @ManyToOne
    @JoinColumn(name = "build_attempt_id")
    public CicdBuildAttempt buildAttempt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    public Map<String, Object> payload;

    @Column(name = "processing_note", columnDefinition = "text")
    public String processingNote;

    @CreationTimestamp
    @Column(name = "received_at", nullable = false, updatable = false)
    public LocalDateTime receivedAt;

    @Column(name = "processed_at")
    public LocalDateTime processedAt;
}
