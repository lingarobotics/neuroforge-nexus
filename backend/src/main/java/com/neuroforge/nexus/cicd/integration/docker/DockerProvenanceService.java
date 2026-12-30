package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdImageBuildEvidence;
import com.neuroforge.nexus.cicd.domain.CicdPublication;
import com.neuroforge.nexus.cicd.domain.ContainerImage;
import com.neuroforge.nexus.cicd.domain.DockerImageArtifactLink;
import com.neuroforge.nexus.cicd.domain.DockerImageArtifactLink.MatchMethod;
import com.neuroforge.nexus.cicd.domain.DockerImageArtifactLink.VerificationStatus;
import com.neuroforge.nexus.cicd.domain.DockerLocalImage;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import com.neuroforge.nexus.cicd.repository.CicdImageBuildEvidenceRepository;
import com.neuroforge.nexus.cicd.repository.CicdPublicationRepository;
import com.neuroforge.nexus.cicd.repository.ContainerImageRepositoryJpa;
import com.neuroforge.nexus.cicd.repository.DockerImageArtifactLinkRepository;
import com.neuroforge.nexus.cicd.repository.DockerLocalImageRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves immutable provenance between locally observed Docker images and verified
 * CI/CD registry artifacts (ContainerImage, CicdPublication, CicdImageBuildEvidence).
 * Mutable tags and labels alone never promote an image to VERIFIED provenance.
 */
@Service
public class DockerProvenanceService {

    private final DockerLocalImageRepository localImages;
    private final ContainerImageRepositoryJpa registryImages;
    private final DockerImageArtifactLinkRepository artifactLinks;
    private final CicdPublicationRepository publications;
    private final CicdBuildAttemptRepository attempts;
    private final CicdImageBuildEvidenceRepository buildEvidence;

    public DockerProvenanceService(
            DockerLocalImageRepository localImages,
            ContainerImageRepositoryJpa registryImages,
            DockerImageArtifactLinkRepository artifactLinks,
            CicdPublicationRepository publications,
            CicdBuildAttemptRepository attempts,
            CicdImageBuildEvidenceRepository buildEvidence) {
        this.localImages = localImages;
        this.registryImages = registryImages;
        this.artifactLinks = artifactLinks;
        this.publications = publications;
        this.attempts = attempts;
        this.buildEvidence = buildEvidence;
    }

    public record ProducerSummary(
            Long attemptId,
            Long buildId,
            String commitSha,
            String branch,
            String provider,
            String publicationState,
            Long imageBuildDurationMs,
            String timingSource) {}

    public record ProvenanceReport(
            Long localImageObservationId,
            String dockerImageId,
            String verificationStatus,
            List<ProducerSummary> producers) {}

    public record AvailabilityReport(
            Long localImageObservationId,
            String dockerImageId,
            boolean locallyPresent,
            Instant lastLocalObservationAt,
            String registryAvailability,
            String retentionStatus,
            String retentionPolicyReference,
            Instant lastRegistryVerifiedAt) {}

    @Transactional
    public List<DockerImageArtifactLink> correlateByDigest(Long localImageId, List<String> repoDigests) {
        DockerLocalImage local = localImages.findById(localImageId).orElse(null);
        if (local == null || repoDigests == null || repoDigests.isEmpty()) {
            return List.of();
        }
        List<DockerImageArtifactLink> links = new ArrayList<>();
        for (String ref : repoDigests) {
            int at = ref.indexOf('@');
            if (at < 0) {
                continue;
            }
            String digest = ref.substring(at + 1).trim();
            if (!digest.startsWith("sha256:")) {
                continue;
            }
            for (ContainerImage ci : registryImages.findByDigest(digest)) {
                DockerImageArtifactLink link = artifactLinks
                        .findByLocalImageIdAndContainerImageIdAndMatchMethod(local.id, ci.id, MatchMethod.REPO_DIGEST)
                        .orElseGet(DockerImageArtifactLink::new);
                link.localImage = local;
                link.containerImage = ci;
                link.observedRepositoryDigest = digest;
                link.matchMethod = MatchMethod.REPO_DIGEST;
                link.verificationStatus = ci.digestVerified
                        ? VerificationStatus.VERIFIED
                        : VerificationStatus.SUPPORTED_BY_METADATA;
                link.verifiedAt = ci.digestVerified ? Instant.now() : null;
                links.add(artifactLinks.save(link));
            }
        }
        return links;
    }

    List<Long> linkRegistryEvidence(DockerLocalImage local, Long connectionId, String path, String digest,
                                    RegistryReconciliation.Evidence evidence) {
        List<Long> verified = new ArrayList<>();
        if (!evidence.qualifiedDigest()) return verified;
        for (ContainerImage image : registryImages.findByDigest(digest)) {
            var repo = org.hibernate.Hibernate.unproxy(image.imageRepository,
                    com.neuroforge.nexus.cicd.domain.ContainerImageRepository.class);
            if (!connectionId.equals(repo.registryConnection.id) || !path.equals(repo.imageRepository)
                    || repo.status != com.neuroforge.nexus.cicd.domain.CicdEnums.AssociationStatus.ACTIVE) continue;
            var link = artifactLinks.findByLocalImageIdAndContainerImageIdAndMatchMethod(
                    local.id, image.id, MatchMethod.REPO_DIGEST).orElseGet(DockerImageArtifactLink::new);
            link.localImage = local;
            link.containerImage = image;
            link.matchMethod = MatchMethod.REPO_DIGEST;
            link.observedRepositoryDigest = digest;
            link.platformManifestDigest = evidence.platformDigest();
            link.configDigest = evidence.configDigest();
            link.verificationStatus = evidence.status();
            link.verifiedAt = evidence.status() == VerificationStatus.VERIFIED ? Instant.now() : null;
            artifactLinks.save(link);
            if (link.verifiedAt != null && image.digestVerified) {
                publications.findByImageId(image.id).stream()
                        .filter(p -> repo.id.equals(p.repositoryId) && digest.equals(p.digest) && "VERIFIED".equals(p.state))
                        .forEach(p -> verified.add(p.attemptId));
            }
        }
        return verified;
    }

    @Transactional(readOnly = true)
    public ProvenanceReport getProvenance(Long localImageId) {
        DockerLocalImage local = localImages.findById(localImageId)
                .orElseThrow(() -> new IllegalArgumentException("Local image not found"));
        List<DockerImageArtifactLink> links = artifactLinks.findByLocalImageId(local.id);
        if (links.isEmpty()) {
            return new ProvenanceReport(local.id, local.dockerImageId, VerificationStatus.UNVERIFIED.name(), List.of());
        }
        List<ProducerSummary> producers = new ArrayList<>();
        VerificationStatus overall = VerificationStatus.UNVERIFIED;
        for (DockerImageArtifactLink link : links) {
            if (link.verificationStatus == VerificationStatus.VERIFIED) {
                overall = VerificationStatus.VERIFIED;
            }
            List<CicdPublication> pubs = publications.findByImageId(link.containerImage.id);
            List<CicdImageBuildEvidence> timings = buildEvidence.findByImageId(link.containerImage.id);
            for (CicdPublication pub : pubs) {
                CicdBuildAttempt attempt = attempts.findById(pub.attemptId).orElse(null);
                CicdImageBuildEvidence timing = timings.stream()
                        .filter(t -> t.attempt.id.equals(pub.attemptId))
                        .findFirst()
                        .orElse(null);
                producers.add(new ProducerSummary(
                        pub.attemptId,
                        attempt != null && attempt.build != null ? attempt.build.id : null,
                        attempt != null && attempt.build != null ? attempt.build.commitSha : null,
                        attempt != null && attempt.build != null ? attempt.build.branch : null,
                        attempt != null && attempt.executionProvider != null ? attempt.executionProvider.name() : null,
                        pub.state,
                        timing != null ? timing.durationMs : null,
                        timing != null ? timing.timingSource.name() : "UNAVAILABLE"));
            }
        }
        return new ProvenanceReport(local.id, local.dockerImageId, overall.name(), producers);
    }

    @Transactional(readOnly = true)
    public AvailabilityReport getAvailability(Long localImageId) {
        DockerLocalImage local = localImages.findById(localImageId)
                .orElseThrow(() -> new IllegalArgumentException("Local image not found"));
        List<DockerImageArtifactLink> links = artifactLinks.findByLocalImageId(local.id);
        ContainerImage primary = links.isEmpty() ? null : links.get(0).containerImage;
        return new AvailabilityReport(
                local.id,
                local.dockerImageId,
                local.removedAt == null,
                local.lastSeenAt,
                primary != null ? primary.availabilityStatus.name() : "UNVERIFIED",
                primary != null ? primary.retentionStatus.name() : "UNKNOWN",
                primary != null ? primary.retentionPolicyReference : null,
                primary != null ? primary.lastRegistryVerifiedAt : null);
    }
}
