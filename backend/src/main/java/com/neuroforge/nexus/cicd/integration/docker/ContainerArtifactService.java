package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdEnums.AssociationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.DiscoveryMode;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ImageAvailabilityStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.ContainerImage;
import com.neuroforge.nexus.cicd.domain.ContainerImageRepository;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.integration.docker.ContainerRegistryClient.ManifestResult;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import com.neuroforge.nexus.cicd.repository.ContainerImageRepositoryJpa;
import com.neuroforge.nexus.cicd.repository.ContainerImageRepositoryRepository;
import com.neuroforge.nexus.cicd.repository.RepositoryIntegrationRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Manages container image repositories, OCI manifest/digest discovery,
 * immutable artifact identity, and BuildAttempt-to-image association.
 */
@Service
public class ContainerArtifactService {
    private final ContainerImageRepositoryRepository imageRepos;
    private final ContainerImageRepositoryJpa images;
    private final RepositoryIntegrationRepository repoIntegrations;
    private final CicdBuildAttemptRepository attempts;
    private final ProviderConnectionService connectionService;
    private final ContainerRegistryClient registryClient;
    private final CicdAccessService access;
    private final CicdAuditService audit;

    public ContainerArtifactService(
            ContainerImageRepositoryRepository imageRepos,
            ContainerImageRepositoryJpa images,
            RepositoryIntegrationRepository repoIntegrations,
            CicdBuildAttemptRepository attempts,
            ProviderConnectionService connectionService,
            ContainerRegistryClient registryClient,
            CicdAccessService access,
            CicdAuditService audit) {
        this.imageRepos = imageRepos;
        this.images = images;
        this.repoIntegrations = repoIntegrations;
        this.attempts = attempts;
        this.connectionService = connectionService;
        this.registryClient = registryClient;
        this.access = access;
        this.audit = audit;
    }

    public List<String> discoverRegistryRepositories(UserAccount actor, Long connectionId) {
        ProviderConnection conn = connectionService.getRequiredActive(connectionId, ProviderType.DOCKER_REGISTRY);
        return registryClient.listCatalogRepositories(conn);
    }

    @Transactional(readOnly = true)
    public List<ContainerImageRepository> listImageRepositories(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return imageRepos.findAllByProjectIdOrderByIdAsc(projectId);
    }

    @Transactional(readOnly = true)
    public List<ContainerImage> listImagesByProject(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return images.findAllByProjectIdOrderByDiscoveredAtDesc(projectId);
    }

    @Transactional
    public ContainerImageRepository associateRepository(
            UserAccount actor,
            Long registryConnectionId,
            Long projectId,
            Long repositoryIntegrationId,
            String imageRepository,
            DiscoveryMode discoveryMode) {
        Project project = access.requirePipelineConfigAuthority(actor, projectId);
        ProviderConnection conn = connectionService.getRequiredActive(registryConnectionId, ProviderType.DOCKER_REGISTRY);
        RepositoryIntegration repoIntegration = null;
        if (repositoryIntegrationId != null) {
            repoIntegration = repoIntegrations.findById(repositoryIntegrationId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository integration not found"));
            if (!repoIntegration.project.id.equals(project.id)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Repository does not belong to this project");
            }
        }
        imageRepos.findByRegistryConnectionIdAndImageRepositoryAndProjectId(
                        conn.id, imageRepository.trim(), project.id)
                .ifPresent(existing -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Container image repository already associated");
                });

        ContainerImageRepository repo = new ContainerImageRepository();
        repo.registryConnection = conn;
        repo.project = project;
        repo.repositoryIntegration = repoIntegration;
        repo.imageRepository = imageRepository.trim();
        repo.discoveryMode = discoveryMode == null ? DiscoveryMode.AUTOMATIC : discoveryMode;
        repo.status = AssociationStatus.ACTIVE;
        repo.associatedBy = actor;
        repo = imageRepos.save(repo);

        audit.record("CONTAINER_REPO_ASSOCIATED", actor, "CONTAINER_IMAGE_REPO", repo.id.toString(),
                Map.of("projectId", project.id, "imageRepository", repo.imageRepository));
        return repo;
    }

    @Transactional
    public List<ContainerImage> discoverImagesFromRegistry(UserAccount actor, Long imageRepositoryId) {
        ContainerImageRepository repo = getImageRepository(imageRepositoryId);
        access.requireProjectAccess(actor, repo.project.id);
        ProviderConnection conn = repo.registryConnection;

        List<String> tags = registryClient.listTags(conn, repo.imageRepository);
        List<ContainerImage> discovered = new ArrayList<>();
        for (String tag : tags) {
            ManifestResult manifest = registryClient.fetchManifest(conn, repo.imageRepository, tag);
            if (manifest.digest() == null || manifest.digest().isBlank()) {
                continue;
            }
            ContainerImage img = images.findByImageRepositoryIdAndDigest(repo.id, manifest.digest())
                    .orElseGet(() -> {
                        ContainerImage c = new ContainerImage();
                        c.imageRepository = repo;
                        c.project = repo.project;
                        c.digest = manifest.digest();
                        return c;
                    });
            img.tag = tag;
            img.mediaType = manifest.mediaType();
            img.sizeBytes = manifest.sizeBytes();
            img.digestVerified = true;
            img.availabilityStatus = ImageAvailabilityStatus.AVAILABLE;
            discovered.add(images.save(img));
        }
        return discovered;
    }

    @Transactional
    public ContainerImage recordPublishedImage(
            UserAccount actor,
            Long imageRepositoryId,
            Long buildAttemptId,
            String digest,
            String tag,
            String mediaType,
            Long sizeBytes,
            String os,
            String architecture,
            Map<String, Object> labels,
            boolean verifyWithRegistry) {
        ContainerImageRepository repo = getImageRepository(imageRepositoryId);
        access.requireProjectAccess(actor, repo.project.id);

        String normalizedDigest = validateImmutableDigest(digest);
        CicdBuildAttempt attempt = null;
        if (buildAttemptId != null) {
            attempt = attempts.findById(buildAttemptId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "BuildAttempt not found"));
            if (!attempt.build.project.id.equals(repo.project.id)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BuildAttempt belongs to another project");
            }
        }

        boolean verified = false;
        if (verifyWithRegistry) {
            verified = registryClient.verifyDigestExists(repo.registryConnection, repo.imageRepository, normalizedDigest);
        }

        ContainerImage img = images.findByImageRepositoryIdAndDigest(repo.id, normalizedDigest)
                .orElseGet(() -> {
                    ContainerImage c = new ContainerImage();
                    c.imageRepository = repo;
                    c.project = repo.project;
                    c.digest = normalizedDigest;
                    return c;
                });
        if (attempt != null) {
            img.buildAttempt = attempt;
            img.pipeline = attempt.pipeline;
        }
        img.tag = (tag == null || tag.isBlank()) ? null : tag.trim();
        img.mediaType = mediaType;
        img.sizeBytes = sizeBytes;
        img.os = os;
        img.architecture = architecture;
        img.labels = labels;
        img.digestVerified = verified;
        img.availabilityStatus = verified || !verifyWithRegistry
                ? ImageAvailabilityStatus.AVAILABLE
                : ImageAvailabilityStatus.UNVERIFIED;
        img.publishedAt = LocalDateTime.now();
        img = images.save(img);

        audit.record("CONTAINER_IMAGE_RECORDED", actor, "CONTAINER_IMAGE", img.id.toString(),
                Map.of("digest", img.digest, "verified", img.digestVerified,
                        "buildAttemptId", buildAttemptId == null ? 0L : buildAttemptId));
        return img;
    }

    public static String validateImmutableDigest(String digest) {
        if (digest == null || !digest.trim().startsWith("sha256:") || digest.trim().length() < 15) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "An immutable OCI sha256 digest is required (tags like 'latest' are not immutable identities)");
        }
        return digest.trim();
    }

    public ContainerImageRepository getImageRepository(Long id) {
        return imageRepos.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Container image repository not found"));
    }
}
