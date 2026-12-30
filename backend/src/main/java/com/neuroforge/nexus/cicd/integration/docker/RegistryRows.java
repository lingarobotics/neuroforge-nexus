package com.neuroforge.nexus.cicd.integration.docker;

import jakarta.persistence.*;
import java.time.Instant;

/** Persistence-only types. Manifest descriptors are immutable, bounded JSON documents. */
final class RegistryRows {
    private RegistryRows() {}

    @MappedSuperclass
    static class Row {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
        Long id;
    }

    @Entity(name = "RegistryRepo") @Table(name = "registry_repositories")
    static class Repo extends Row {
        Long connectionId;
        @Column(length = 255) String repositoryPath;
        @Column(length = 20) String visibility = "UNKNOWN";
        @Column(length = 40) String accessStatus = "UNKNOWN";
        Instant firstSeenAt = Instant.now();
        Instant lastSeenAt = firstSeenAt;
        Instant lastVerifiedAt;
    }

    @Entity(name = "RegistryManifest") @Table(name = "registry_manifests")
    static class StoredManifest extends Row {
        Long repositoryId;
        @Column(length = 71) String digest;
        @Column(columnDefinition = "text") String descriptors;
        Instant verifiedAt;
    }

    @Entity(name = "RegistryTag") @Table(name = "registry_tags")
    static class Tag extends Row {
        Long repositoryId;
        @Column(length = 128) String tag;
        @Column(length = 71) String digest;
        Instant lastSeenAt;
        Instant changedAt;
    }

    @Entity(name = "RegistryRun") @Table(name = "registry_runs")
    static class Run extends Row {
        Long connectionId;
        Long repositoryId;
        @Column(length = 24) String operation;
        @Column(length = 24) String status = "IN_PROGRESS";
        Instant startedAt = Instant.now();
        Instant completedAt;
        int observed;
        int failed;
        @Column(length = 64) String continuation;
        long generation;
        long credentialGeneration;
        @Column(length = 64) String failureCategory;
        int retrySeconds;
        @Column(length = 36) String correlationId = java.util.UUID.randomUUID().toString();
    }

    @Entity(name = "RegistryMatch") @Table(name = "registry_matches")
    static class Match extends Row {
        Long repositoryId;
        @Column(length = 71) String digest;
        Long localImageId;
        @Column(columnDefinition = "text") String evidence;
        Instant checkedAt;
    }
}
