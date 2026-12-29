package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "cicd_publications")
public class CicdPublication {
    @Id public Long attemptId;
    @Column(nullable = false) public Long repositoryId;
    @Column(nullable = false, length = 71) public String digest;
    public Long imageId;
    @Column(nullable = false, length = 24) public String state;
    public LocalDateTime reportedAt;
    public LocalDateTime verifiedAt;
}
