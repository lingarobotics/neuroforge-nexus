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
    private final com.neuroforge.nexus.cicd.repository.CicdPublicationRepository publications;

    public ContainerArtifactService(
            ContainerImageRepositoryRepository imageRepos,
            ContainerImageRepositoryJpa images,
            RepositoryIntegrationRepository repoIntegrations,
            CicdBuildAttemptRepository attempts,
            ProviderConnectionService connectionService,
            ContainerRegistryClient registryClient,
            CicdAccessService access,
            CicdAuditService audit, com.neuroforge.nexus.cicd.repository.CicdPublicationRepository publications) {
        this.publications = publications;
        this.imageRepos = imageRepos;
        this.images = images;
        this.repoIntegrations = repoIntegrations;
        this.attempts = attempts;
        this.connectionService = connectionService;
        this.registryClient = registryClient;
        this.access = access;
        this.audit = audit;
    }

    public record Publication(Long attemptId, Long repositoryId, String digest, Long imageId, String state,
                              LocalDateTime reportedAt, LocalDateTime verifiedAt) {}

    public List<Publication> publications(UserAccount actor, Long projectId) {
        access.requireProjectAccess(actor, projectId);
        return publications.history(projectId).stream().map(p -> new Publication(p.attemptId, p.repositoryId,
                p.digest, p.imageId, p.state, p.reportedAt, p.verifiedAt)).toList();
    }

    public List<String> discoverRegistryRepositories(UserAccount actor, Long connectionId) {
        access.requireAdmin(actor, "discover global registry catalog");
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
        ContainerRegistryClient.repositoryPath(imageRepository);
        Project project = access.requirePipelineConfigAuthority(actor, projectId);
        ProviderConnection conn = connectionService.getRequiredActive(registryConnectionId, ProviderType.DOCKER_REGISTRY);
        if (conn.registryKind != null) access.requireAdmin(actor, "grant project access to registry repository");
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
        access.requireBuildOperationAuthority(actor, repo.project.id);
        if (repo.status != AssociationStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Image repository is not active");
        }
        ProviderConnection conn = repo.registryConnection;

        List<String> tags = registryClient.listTags(conn, repo.imageRepository);
        List<ContainerImage> discovered = new ArrayList<>();
        for (String tag : tags.stream().limit(100).toList()) {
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
            var immutable = registryClient.fetchManifest(conn, repo.imageRepository, manifest.digest());
            if (!manifest.digest().equals(immutable.digest()) || !manifest.mediaType().equals(immutable.mediaType())) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Registry representation changed");
            }
            img.tag = tag;
            img.mediaType = manifest.mediaType();
            img.sizeBytes = manifest.sizeBytes();
            img.manifestVerifiedAt = LocalDateTime.now();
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

        validateImmutableDigest(digest);
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Publication evidence must come from the approved CI execution. Use registry discovery for existing images.");
    }

    public static String validateImmutableDigest(String digest) {
        if (digest == null || !digest.matches("sha256:[0-9a-f]{64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a canonical SHA-256 OCI digest");
        }
        return digest;
    }

    public ContainerImageRepository getImageRepository(Long id) {
        return imageRepos.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Container image repository not found"));
    }
}
