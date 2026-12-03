package com.neuroforge.nexus.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.Map;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "audit_logs")
public class AuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne
    @JoinColumn(name = "actor_id")
    public UserAccount actor;

    @Column(nullable = false, length = 100)
    public String action;

    @Column(name = "target_type", nullable = false, length = 100)
    public String targetType;

    @Column(name = "target_id", length = 255)
    public String targetId;

    @CreationTimestamp
    @Column(name = "timestamp", nullable = false, updatable = false)
    public LocalDateTime timestamp;

    @Column(name = "correlation_id", length = 255)
    public String correlationId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    public Map<String, Object> metadata;
}
