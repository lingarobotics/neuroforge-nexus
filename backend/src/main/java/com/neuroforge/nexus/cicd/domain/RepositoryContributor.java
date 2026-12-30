package com.neuroforge.nexus.cicd.domain;

import com.neuroforge.nexus.domain.UserAccount;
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
@Table(name = "repository_contributors")
public class RepositoryContributor {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "repository_integration_id", nullable = false)
    public RepositoryIntegration repositoryIntegration;

    @ManyToOne(optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    public UserAccount user;

    @ManyToOne(optional = false)
    @JoinColumn(name = "assigned_by", nullable = false)
    public UserAccount assignedBy;

    @CreationTimestamp
    @Column(name = "assigned_at", nullable = false, updatable = false)
    public LocalDateTime assignedAt;

    @Column(name = "ended_at")
    public LocalDateTime endedAt;
}
