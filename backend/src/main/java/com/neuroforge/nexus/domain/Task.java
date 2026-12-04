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
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "tasks")
public class Task {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    public Project project;

    @ManyToOne(optional = false)
    @JoinColumn(name = "sprint_id", nullable = false)
    public Sprint sprint;

    @Column(nullable = false, length = 200)
    public String title;

    @Column(columnDefinition = "text")
    public String description;

    @ManyToOne
    @JoinColumn(name = "assignee_id")
    public UserAccount assignee;

    @ManyToOne(optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    public UserAccount createdBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    public TaskPriority priority = TaskPriority.MEDIUM;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    public TaskStatus status = TaskStatus.TODO;

    @Column(name = "story_points", nullable = false)
    public Integer storyPoints;

    @Column(name = "completed_at")
    public LocalDateTime completedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;
}
