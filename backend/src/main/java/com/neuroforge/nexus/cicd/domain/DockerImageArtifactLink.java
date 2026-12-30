package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "docker_image_artifact_links")
public class DockerImageArtifactLink {
    public enum MatchMethod { REPO_DIGEST, MANIFEST_INDEX, CONFIG_DIGEST, LABEL_ONLY }
    public enum VerificationStatus { VERIFIED, SUPPORTED_BY_METADATA, AMBIGUOUS, UNVERIFIED, UNAVAILABLE, MISMATCH }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "local_image_id", nullable = false)
    public DockerLocalImage localImage;

    @ManyToOne(optional = false)
    @JoinColumn(name = "container_image_id", nullable = false)
    public ContainerImage containerImage;

    @Column(name = "observed_repository_digest", length = 128)
    public String observedRepositoryDigest;

    @Column(name = "platform_manifest_digest", length = 128)
    public String platformManifestDigest;

    @Column(name = "config_digest", length = 128)
    public String configDigest;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_method", nullable = false, length = 32)
    public MatchMethod matchMethod;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 32)
    public VerificationStatus verificationStatus;

    @Column(name = "verified_at")
    public Instant verifiedAt;
}
