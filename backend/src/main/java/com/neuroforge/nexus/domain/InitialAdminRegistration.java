package com.neuroforge.nexus.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "initial_admin_registration")
public class InitialAdminRegistration {
    @Id
    public Long id;

    @Column(name = "authorized_email", length = 255)
    public String authorizedEmail;

    @Column(nullable = false, length = 50)
    public String status;

    @Column(name = "completed_at")
    public LocalDateTime completedAt;

    @Column(name = "correlation_id", length = 255)
    public String correlationId;

    @Column(name = "keycloak_subject", length = 255)
    public String keycloakSubject;

    @Column(name = "verification_expires_at")
    public LocalDateTime verificationExpiresAt;

    @Column(name = "processing_until")
    public LocalDateTime processingUntil;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
