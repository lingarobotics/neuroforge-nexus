package com.neuroforge.nexus.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "resignation_requests")
public class ResignationRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    public UserAccount employee;

    @Column(nullable = false, length = 1000)
    public String reason;

    @Column(nullable = false, length = 20)
    public String status = "PENDING";

    @CreationTimestamp
    @Column(name = "requested_at", nullable = false, updatable = false)
    public LocalDateTime requestedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by")
    public UserAccount reviewedBy;

    @Column(name = "reviewed_at")
    public LocalDateTime reviewedAt;

    @Column(name = "rejection_reason", columnDefinition = "text")
    public String rejectionReason;

    @Column(name = "cooldown_until")
    public LocalDateTime cooldownUntil;
}
