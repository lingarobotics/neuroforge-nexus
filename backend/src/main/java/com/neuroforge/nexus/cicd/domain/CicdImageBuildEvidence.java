package com.neuroforge.nexus.cicd.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "cicd_image_build_evidence")
public class CicdImageBuildEvidence {
    public enum TimingSource { BUILDKIT, JENKINS_STAGE, GITHUB_STEP, UNAVAILABLE }
    public enum VerificationStatus { VERIFIED, REPORTED, MISMATCH, UNVERIFIED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "attempt_id", nullable = false)
    public CicdBuildAttempt attempt;

    @ManyToOne(optional = false)
    @JoinColumn(name = "repository_id", nullable = false)
    public ContainerImageRepository repository;

    @ManyToOne
    @JoinColumn(name = "image_id")
    public ContainerImage image;

    @Column(name = "output_digest", nullable = false, length = 128)
    public String outputDigest;

    @Column(length = 64)
    public String platform;

    @Column(name = "build_started_at")
    public Instant buildStartedAt;

    @Column(name = "build_completed_at")
    public Instant buildCompletedAt;

    @Column(name = "duration_ms")
    public Long durationMs;

    @Enumerated(EnumType.STRING)
    @Column(name = "timing_source", nullable = false, length = 32)
    public TimingSource timingSource;

    @Column(nullable = false, length = 32)
    public String result;

    @Column(name = "evidence_version", nullable = false, length = 16)
    public String evidenceVersion = "1.0";

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 32)
    public VerificationStatus verificationStatus;

    @Column(name = "evidence_fingerprint", nullable = false, length = 128)
    public String evidenceFingerprint;
}
