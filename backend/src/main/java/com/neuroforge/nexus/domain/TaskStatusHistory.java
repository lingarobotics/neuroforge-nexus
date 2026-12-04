package com.neuroforge.nexus.domain;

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
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "task_status_history")
public class TaskStatusHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "task_id", nullable = false)
    public Task task;

    @ManyToOne(optional = false)
    @JoinColumn(name = "sprint_id", nullable = false)
    public Sprint sprint;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status", length = 30)
    public TaskStatus previousStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status", nullable = false, length = 30)
    public TaskStatus newStatus;

    @Column(name = "story_points", nullable = false)
    public Integer storyPoints;

    @ManyToOne(optional = false)
    @JoinColumn(name = "changed_by", nullable = false)
    public UserAccount changedBy;

    @CreationTimestamp
    @Column(name = "changed_at", nullable = false, updatable = false)
    public LocalDateTime changedAt;
}
