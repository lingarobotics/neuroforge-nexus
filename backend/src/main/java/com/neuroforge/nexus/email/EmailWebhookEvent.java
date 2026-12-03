package com.neuroforge.nexus.email;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "brevo_webhook_events")
public class EmailWebhookEvent {
    @Id
    @Column(name = "event_key", length = 64)
    public String eventKey;

    @CreationTimestamp
    @Column(name = "processed_at", nullable = false, updatable = false)
    public LocalDateTime processedAt;
}
