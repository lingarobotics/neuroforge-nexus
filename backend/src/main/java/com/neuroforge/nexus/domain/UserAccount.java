package com.neuroforge.nexus.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "users", uniqueConstraints = {
        @UniqueConstraint(name = "uq_users_user_id", columnNames = "user_id"),
        @UniqueConstraint(name = "uq_users_keycloak_subject", columnNames = "keycloak_subject"),
        @UniqueConstraint(name = "uq_users_email", columnNames = "email")
})
public class UserAccount {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "user_id", nullable = false, length = 50)
    public String userId;

    @Column(name = "keycloak_subject", nullable = false, length = 255)
    public String keycloakSubject;

    @Column(nullable = false, length = 200)
    public String name;

    @Column(nullable = false, length = 255)
    public String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    public AppRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "employment_status", nullable = false, length = 50)
    public EmploymentStatus employmentStatus;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
