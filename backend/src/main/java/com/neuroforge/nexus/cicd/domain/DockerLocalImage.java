package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "docker_local_images")
public class DockerLocalImage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "engine_incarnation_id", nullable = false)
    public DockerEngineIncarnation engineIncarnation;

    @Column(name = "docker_image_id", nullable = false, length = 128)
    public String dockerImageId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "repo_tags_json", columnDefinition = "jsonb")
    public String repoTagsJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "repo_digests_json", columnDefinition = "jsonb")
    public String repoDigestsJson;

    @Column(name = "created_at")
    public Instant createdAt;

    @Column(name = "size_bytes")
    public Long sizeBytes;

    @Column(length = 64)
    public String architecture;

    @Column(name = "operating_system", length = 64)
    public String operatingSystem;

    @Column(name = "parent_image_id", length = 128)
    public String parentImageId;

    @Column(name = "config_digest", length = 128)
    public String configDigest;

    @Column(name = "first_seen_at", nullable = false)
    public Instant firstSeenAt = Instant.now();

    @Column(name = "last_seen_at", nullable = false)
    public Instant lastSeenAt = Instant.now();

    @Column(name = "missing_since")
    public Instant missingSince;

    @Column(name = "removed_at")
    public Instant removedAt;
}
