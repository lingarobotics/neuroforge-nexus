package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.*;
import com.neuroforge.nexus.cicd.domain.DockerImageArtifactLink.VerificationStatus;
import com.neuroforge.nexus.cicd.repository.DockerLocalImageRepository;
import jakarta.persistence.EntityManager;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
class RegistryReconciliation {
    private final EntityManager db;
    private final DockerLocalImageRepository images;
    private final DockerProvenanceService provenance;

    RegistryReconciliation(EntityManager db, DockerLocalImageRepository images, DockerProvenanceService provenance) {
        this.db = db;
        this.images = images;
        this.provenance = provenance;
    }

    record Evidence(String localImage, String repository, boolean localPresent, boolean qualifiedDigest,
                    boolean tagged, String platform, String platformDigest, String configDigest,
                    boolean configMatch, VerificationStatus status, List<Long> verifiedAttempts) {}

    void record(ProviderConnection connection, RegistryRows.Repo repo, Long localId, String digest, OciInventory inventory) {
        var local = images.findById(localId).orElseThrow();
        var kind = connection.registryKind == null ? RegistryProvider.OCI_GENERIC : RegistryProvider.valueOf(connection.registryKind);
        String name = kind.identity(URI.create(connection.baseUrl)) + "/" + repo.repositoryPath;
        Evidence e = compare(local, name, digest, inventory.manifests());
        var attempts = provenance.linkRegistryEvidence(local, connection.id, repo.repositoryPath, digest, e);
        var match = db.createQuery("from RegistryMatch where repositoryId=:r and digest=:d and localImageId=:i",
                        RegistryRows.Match.class).setParameter("r", repo.id).setParameter("d", digest)
                .setParameter("i", localId).getSingleResultOrNull();
        if (match == null) {
            match = new RegistryRows.Match();
            match.repositoryId = repo.id;
            match.digest = digest;
            match.localImageId = localId;
        }
        match.checkedAt = Instant.now();
        match.evidence = RegistryInventoryService.JSON.writeValueAsString(new Evidence(e.localImage, name,
                e.localPresent, e.qualifiedDigest, e.tagged, e.platform, e.platformDigest, e.configDigest,
                e.configMatch, e.status, attempts));
        if (match.id == null) db.persist(match);
    }

    private static List<String> references(String json) {
        if (json == null) return List.of();
        List<String> result = new ArrayList<>();
        for (var item : RegistryInventoryService.JSON.readTree(json)) {
            String ref = item.asString("");
            if (ref.startsWith("registry-1.docker.io/") || ref.startsWith("index.docker.io/")) {
                ref = "docker.io" + ref.substring(ref.indexOf('/'));
            }
            result.add(ref);
        }
        return result;
    }

    static Evidence compare(DockerLocalImage local, String name, String digest, Collection<OciInventory.Manifest> manifests) {
        var root = manifests.stream().filter(m -> m.digest().equals(digest)).findFirst().orElseThrow();
        // The containerd image store can report the root descriptor as Id, not the config digest.
        boolean rootIdentity = local.configDigest == null && digest.equals(local.dockerImageId);
        String config = rootIdentity ? null : local.configDigest == null ? local.dockerImageId : local.configDigest;
        var refs = references(local.repoDigestsJson);
        boolean qualified = refs.contains(name + "@" + digest);
        boolean tagged = references(local.repoTagsJson).stream().anyMatch(t -> t.startsWith(name + ":"));
        var candidates = new ArrayList<OciInventory.Manifest>();
        String platform = null;
        if (root.config() != null) candidates.add(root);
        for (var d : root.children()) {
            if ("unknown".equals(d.os()) || "unknown".equals(d.architecture())) continue;
            if (local.operatingSystem != null && !local.operatingSystem.equalsIgnoreCase(d.os())) continue;
            if (local.architecture != null && !local.architecture.equalsIgnoreCase(d.architecture())) continue;
            var child = manifests.stream().filter(m -> m.digest().equals(d.digest())).findFirst().orElseThrow();
            if (child.config().digest().equals(config)) {
                candidates.add(child);
                platform = Objects.toString(d.os(), "?") + "/" + Objects.toString(d.architecture(), "?")
                        + (d.variant() == null ? "" : "/" + d.variant());
            }
        }
        var selected = candidates.size() == 1 ? candidates.getFirst() : null;
        String found = selected == null ? null : selected.config().digest();
        boolean same = found != null && found.equals(config);
        VerificationStatus status;
        if (candidates.size() > 1) status = VerificationStatus.AMBIGUOUS;
        else if ((same || rootIdentity) && qualified) status = VerificationStatus.VERIFIED;
        else if (same) status = VerificationStatus.SUPPORTED_BY_METADATA;
        else if (qualified && config != null && config.matches("sha256:[0-9a-f]{64}")) status = VerificationStatus.MISMATCH;
        else status = VerificationStatus.UNVERIFIED;
        return new Evidence(local.dockerImageId, name, local.removedAt == null, qualified, tagged, platform,
                selected == null ? null : selected.digest(), found, same, status, List.of());
    }
}
