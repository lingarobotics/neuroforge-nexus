package com.neuroforge.nexus.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "account_deactivation_outbox")
public class DeactivationOutbox {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "user_id", nullable = false)
    public Long userId;

    @Column(name = "keycloak_subject", nullable = false, length = 255)
    public String keycloakSubject;

    @Column(nullable = false, length = 50)
    public String status = "PENDING";

    @Column(nullable = false)
    public int attempts;

    @Column(name = "event_key", length = 160)
    public String eventKey;

    @Column(name = "max_attempts", nullable = false)
    public int maxAttempts = 5;

    @Column(name = "next_attempt_at", nullable = false)
    public LocalDateTime nextAttemptAt = LocalDateTime.now();

    @Column(name = "locked_by", length = 255)
    public String lockedBy;

    @Column(name = "locked_at")
    public LocalDateTime lockedAt;

    @Column(name = "last_attempt_at")
    public LocalDateTime lastAttemptAt;

    @Column(name = "last_error", columnDefinition = "text")
    public String lastError;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
