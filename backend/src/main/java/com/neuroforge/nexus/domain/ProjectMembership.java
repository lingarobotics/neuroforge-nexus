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
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "project_memberships")
public class ProjectMembership {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @ManyToOne(optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    public UserAccount user;

    @CreationTimestamp
    @Column(name = "assigned_at", nullable = false, updatable = false)
    public LocalDateTime assignedAt;

    @Column(name = "ended_at")
    public LocalDateTime endedAt;

    @Column(name = "assignment_status", nullable = false, length = 50)
    public String assignmentStatus = "ACTIVE";
}
