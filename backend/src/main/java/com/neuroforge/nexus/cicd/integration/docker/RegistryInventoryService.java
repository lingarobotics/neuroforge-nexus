package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.CicdEnums.*;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.integration.docker.RegistryRows.*;
import com.neuroforge.nexus.cicd.repository.ProviderConnectionRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.neuroforge.nexus.domain.UserAccount;
import jakarta.persistence.EntityManager;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
class RegistryInventoryService {
    private static final Logger LOG = LoggerFactory.getLogger(RegistryInventoryService.class);
    static final ObjectMapper JSON = new ObjectMapper();
    private final EntityManager db;
    private final ProviderConnectionService connections;
    private final ProviderConnectionRepository providers;
    private final ContainerRegistryClient client;
    private final CicdAccessService access;
    private final CicdAuditService audit;
    private final TransactionTemplate tx;
    private final RegistryReconciliation reconciliation;

    RegistryInventoryService(EntityManager db, ProviderConnectionService connections, ProviderConnectionRepository providers,
            ContainerRegistryClient client, CicdAccessService access, CicdAuditService audit, TransactionTemplate tx,
            RegistryReconciliation reconciliation) {
        this.db = db;
        this.connections = connections;
        this.providers = providers;
        this.client = client;
        this.access = access;
        this.audit = audit;
        this.tx = tx;
        this.reconciliation = reconciliation;
    }

    record Profile(Long id, String name, String endpoint, String kind, String namespace, String method,
                   String status, String health, String detail, String catalog, Instant lastDiscovery,
                   boolean privateHost, long generation, long credentialGeneration) {
        static Profile from(ProviderConnection c) {
            return new Profile(c.id, c.name, c.baseUrl, c.registryKind == null ? "OCI_GENERIC" : c.registryKind,
                    c.registryNamespace, c.registryKind == null ? "LEGACY" : c.authType, c.status.name(),
                    c.lastHealthStatus.name(), c.lastHealthMessage, c.registryCatalogState, c.registryLastDiscovery,
                    c.privateHost, c.registryGeneration, c.registryCredentialGeneration);
        }
    }

    @Transactional
    public Profile register(UserAccount actor, RegistryController.Registration r) {
        access.requireAdmin(actor, "manage registry profiles");
        String endpoint = r.endpoint().trim().replaceFirst("/$", "");
        String ns = r.namespace() == null || r.namespace().isBlank() ? null : r.namespace().trim();
        URI origin;
        try {
            origin = URI.create(endpoint);
            r.kind().validate(origin, ns, r.method());
        } catch (IllegalArgumentException invalid) {
            throw new RegistryFailure("INVALID_PROFILE");
        }
        boolean basic = "BASIC".equals(r.method());
        boolean anonymous = "ANONYMOUS".equals(r.method());
        if ("BEARER".equals(r.method()) && (r.secret() == null || !r.secret().matches("[a-zA-Z0-9._~+/=-]+"))) {
            throw new RegistryFailure("INVALID_CREDENTIAL_INPUT");
        }
        if (basic != (r.username() != null && !r.username().isBlank())
                || anonymous == (r.secret() != null && !r.secret().isBlank())) throw new RegistryFailure("INVALID_CREDENTIAL_INPUT");
        var c = connections.register(actor, r.name(), ProviderType.DOCKER_REGISTRY, endpoint, r.method(),
                basic ? r.username() : null, anonymous ? null : r.secret(), null,
                r.privateHost() || "http".equals(origin.getScheme()));
        c.registryKind = r.kind().name();
        c.registryNamespace = ns;
        audit.record("REGISTRY_CONNECTION_REGISTERED", actor, "PROVIDER_CONNECTION", c.id.toString(), Map.of("kind", c.registryKind));
        return Profile.from(c);
    }

    private ProviderConnection lock(Long id) {
        providers.lockForChange(id, ProviderType.DOCKER_REGISTRY).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Registry not found"));
        return providers.findById(id).orElseThrow();
    }

    @Transactional
    public Profile configure(UserAccount actor, Long id, String namespace) {
        access.requireAdmin(actor, "configure registry discovery");
        var c = lock(id);
        if (c.registryKind == null || c.status == ConnectionStatus.REVOKED) throw new RegistryFailure("INVALID_PROFILE");
        String ns = namespace == null || namespace.isBlank() ? null : namespace.trim();
        RegistryProvider.valueOf(c.registryKind).validate(URI.create(c.baseUrl), ns, c.authType);
        c.registryNamespace = ns;
        c.registryCatalogState = null;
        c.registryLastDiscovery = null;
        c.registryGeneration++;
        audit.record("REGISTRY_CONNECTION_UPDATED", actor, "PROVIDER_CONNECTION", id.toString(), Map.of());
        return Profile.from(c);
    }

    @Transactional
    public RepoView add(UserAccount actor, Long id, String path) {
        access.requireAdmin(actor, "register repository");
        active(id);
        var repo = repository(id, OciInventory.path(path));
        audit.record("REGISTRY_REPOSITORY_ASSOCIATED", actor, "REGISTRY_REPOSITORY", repo.id.toString(), Map.of());
        return RepoView.from(repo);
    }

    private ProviderConnection active(Long id) {
        lock(id);
        return connections.getRequiredActive(id, ProviderType.DOCKER_REGISTRY);
    }

    private Repo repository(Long id, String path) {
        var repo = db.createQuery("from RegistryRepo where connectionId=:c and repositoryPath=:p", Repo.class)
                .setParameter("c", id).setParameter("p", path).getSingleResultOrNull();
        if (repo == null) {
            repo = new Repo();
            repo.connectionId = id;
            repo.repositoryPath = path;
            db.persist(repo);
        }
        repo.lastSeenAt = Instant.now();
        return repo;
    }

    record Work(ProviderConnection connection, Run run, String path) {}
    enum Operation { PROBE, CATALOG, TAGS, RECONCILE }

    private Repo checked(Long id, Long repositoryId) {
        Repo repo = repositoryId == null ? null : db.find(Repo.class, repositoryId);
        if (repo == null || !id.equals(repo.connectionId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository not found");
        return repo;
    }

    private Work start(UserAccount actor, Long id, RegistryController.Request request) {
        var c = active(id);
        var op = request.operation();
        var repo = op == Operation.TAGS || op == Operation.RECONCILE ? checked(id, request.repositoryId()) : null;
        if (op == Operation.RECONCILE && (request.localId() == null || request.digest() == null
                || db.createQuery("select count(*) from RegistryManifest where repositoryId=:r and digest=:d", Long.class)
                .setParameter("r", repo.id).setParameter("d", request.digest()).getSingleResult() == 0)) {
            throw new RegistryFailure("UNKNOWN_OBSERVATION");
        }
        Run run = new Run();
        run.connectionId = c.id;
        run.repositoryId = repo == null ? null : repo.id;
        run.generation = c.registryGeneration;
        run.credentialGeneration = c.registryCredentialGeneration;
        run.operation = op.name();
        db.persist(run);
        event(actor, run, "REGISTRY_DISCOVERY_STARTED");
        return new Work(c, run, repo == null ? null : repo.repositoryPath);
    }

    public RunView collect(UserAccount actor, Long id, RegistryController.Request request) {
        access.requireAdmin(actor, "collect registry inventory");
        Work work = tx.execute(s -> start(actor, id, request));
        OciInventory inventory = null;
        RegistryFailure failure = null;
        try {
            inventory = client.inventory(work.connection);
            switch (request.operation()) {
                case PROBE -> inventory.probe();
                case RECONCILE -> inventory.immutable(work.path, request.digest());
                default -> inventory.collect(work.path);
            }
        } catch (RegistryFailure e) {
            failure = e;
            var d = e.integrity;
            if (d != null) {
                LOG.warn("OCI INTEGRITY_FAILURE runId={} correlationId={} stage={} repository={} reference={} "
                                + "contentType={} returnedDigest={} expectedDigest={} calculatedDigest={} "
                                + "tagMediaType={} exception={} reason={}",
                        work.run.id, work.run.correlationId, d.stage(), d.repository(), d.reference(),
                        d.contentType(), d.returnedDigest(), d.expectedDigest(), d.calculatedDigest(),
                        d.tagMediaType(), e.getCause() == null ? e.getClass().getSimpleName()
                                : e.getCause().getClass().getSimpleName(), d.reason());
            }
        } catch (RuntimeException e) {
            failure = new RegistryFailure("PROVIDER_UNAVAILABLE");
        }
        final OciInventory result = inventory;
        final RegistryFailure error = failure;
        try {
            return tx.execute(s -> finish(actor, work, request, result, error));
        } catch (RuntimeException e) {
            return tx.execute(s -> finish(actor, work, request, null, new RegistryFailure("PERSISTENCE_FAILURE")));
        }
    }

    private RunView finish(UserAccount actor, Work work, RegistryController.Request request, OciInventory result,
                           RegistryFailure error) {
        var c = lock(work.connection.id);
        Run run = db.find(Run.class, work.run.id);
        run.completedAt = Instant.now();
        long newer = db.createQuery("select count(*) from RegistryRun where connectionId=:c and id>:id and operation=:op "
                + "and coalesce(repositoryId, 0) = :repo", Long.class)
                .setParameter("c", c.id).setParameter("id", run.id).setParameter("op", run.operation)
                .setParameter("repo", run.repositoryId == null ? 0L : run.repositoryId).getSingleResult();
        if (newer > 0 || stale(c, run)) {
            run.status = "CANCELLED";
            run.failureCategory = "SUPERSEDED";
        } else {
            Repo repo = run.repositoryId == null ? null : checked(c.id, run.repositoryId);
            if (result != null) {
                run.continuation = result.continuation;
                for (String name : result.repositories) {
                    var found = repository(c.id, name);
                    if (c.registryKind != null && !"OCI_GENERIC".equals(c.registryKind)) found.visibility = "PUBLIC";
                    run.observed++;
                }
                if (repo != null && (error == null || !result.tags.isEmpty())) {
                    if (request.operation() == Operation.TAGS) repo.lastSeenAt = run.completedAt;
                    saveInventory(repo, result, run);
                    if (!result.manifests().isEmpty()) event(actor, run, "REGISTRY_MANIFEST_VERIFIED");
                    if (request.operation() == Operation.RECONCILE && error == null) {
                        reconciliation.record(c, repo, request.localId(), request.digest(), result);
                        event(actor, run, "REGISTRY_IMAGE_RECONCILED");
                    }
                }
            }
            if (error != null) {
                run.failed = 1;
                run.failureCategory = error.category;
                run.retrySeconds = error.retrySeconds;
            }
            run.status = error == null ? "SUCCEEDED" : run.observed > 0 ? "PARTIAL" : "FAILED";
            if (request.operation() == Operation.PROBE) {
                c.lastHealthCheckedAt = LocalDateTime.now();
                c.lastHealthStatus = error == null ? HealthStatus.HEALTHY : HealthStatus.UNHEALTHY;
                c.lastHealthMessage = error == null ? result.health() : error.category;
                event(actor, run, "REGISTRY_HEALTH_CHECKED");
            } else if (request.operation() == Operation.CATALOG) {
                c.registryCatalogState = error == null ? "SUPPORTED" : "NOT_FOUND".equals(error.category) ? "UNSUPPORTED" : "UNKNOWN";
                if (error == null) c.registryLastDiscovery = run.completedAt;
            } else if (repo != null) {
                repo.accessStatus = error == null ? "READ_PERMITTED" : error.category;
                if (error == null && request.operation() == Operation.TAGS) repo.lastVerifiedAt = run.completedAt;
            }
        }
        event(actor, run, "SUCCEEDED".equals(run.status) ? "REGISTRY_DISCOVERY_COMPLETED" : "REGISTRY_DISCOVERY_FAILED");
        return RunView.from(run);
    }

    static boolean stale(ProviderConnection c, Run run) {
        return c.status != ConnectionStatus.ACTIVE || (c.privateHost && !c.hostApproved)
                || c.registryGeneration != run.generation || c.registryCredentialGeneration != run.credentialGeneration;
    }

    private void event(UserAccount actor, Run run, String name) {
        audit.record(name, actor, "REGISTRY_RUN", run.id.toString(),
                Map.of("connection", run.connectionId, "operation", run.operation, "status", run.status), run.correlationId);
    }

    private void saveInventory(Repo repo, OciInventory result, Run run) {
        for (var manifest : result.manifests()) {
            var row = db.createQuery("from RegistryManifest where repositoryId=:r and digest=:d", StoredManifest.class)
                    .setParameter("r", repo.id).setParameter("d", manifest.digest()).getSingleResultOrNull();
            if (row == null) {
                row = new StoredManifest();
                row.repositoryId = repo.id;
                row.digest = manifest.digest();
                row.descriptors = JSON.writeValueAsString(manifest);
                row.verifiedAt = run.completedAt;
                db.persist(row);
            }
            row.verifiedAt = run.completedAt;
            run.observed++;
        }
        result.tags.forEach((name, digest) -> {
            var row = db.createQuery("from RegistryTag where repositoryId=:r and tag=:t", Tag.class)
                    .setParameter("r", repo.id).setParameter("t", name).getSingleResultOrNull();
            boolean fresh = row == null;
            if (fresh) {
                row = new Tag();
                row.repositoryId = repo.id;
                row.tag = name;
            }
            if (!digest.equals(row.digest)) row.changedAt = run.completedAt;
            row.digest = digest;
            row.lastSeenAt = run.completedAt;
            if (fresh) db.persist(row);
            run.observed++;
        });
    }

    record RepoView(Long id, String path, String visibility, String access, Instant firstSeen, Instant lastSeen, Instant refreshed) {
        static RepoView from(Repo r) {
            return new RepoView(r.id, r.repositoryPath, r.visibility, r.accessStatus, r.firstSeenAt, r.lastSeenAt, r.lastVerifiedAt);
        }
    }

    record RunView(Long id, Long repositoryId, String operation, String status, Instant started, Instant completed,
                   int observed, int failed, String continuation, String error, int retrySeconds, String correlationId) {
        static RunView from(Run r) {
            return new RunView(r.id, r.repositoryId, r.operation, r.status, r.startedAt, r.completedAt, r.observed,
                    r.failed, r.continuation, r.failureCategory, r.retrySeconds, r.correlationId);
        }
    }

    record TagView(String tag, String digest, Instant lastSeen, Instant changed) {}
    record ManifestView(OciInventory.Manifest manifest, Instant verified) {}
    record MatchView(Long localId, String digest, RegistryReconciliation.Evidence evidence, Instant checked) {}
    enum Section { REPOSITORIES, RUNS, TAGS, MANIFESTS, MATCHES }

    @Transactional(readOnly = true)
    public List<Profile> list(UserAccount actor) {
        access.requireAdmin(actor, "view registries");
        return connections.listAll(ProviderType.DOCKER_REGISTRY).stream().map(Profile::from).toList();
    }

    @Transactional(readOnly = true)
    public List<?> page(UserAccount actor, Long id, Long repo, Section section, int page) {
        access.requireAdmin(actor, "view registry observations");
        if (page < 0 || page > 100000) throw new RegistryFailure("INVALID_PAGE");
        if (section != Section.REPOSITORIES && section != Section.RUNS) checked(id, repo);
        return switch (section) {
            case REPOSITORIES -> query("from RegistryRepo where connectionId=:id order by repositoryPath", Repo.class, id, page)
                    .stream().map(RepoView::from).toList();
            case RUNS -> query("from RegistryRun where connectionId=:id order by id desc", Run.class, id, page)
                    .stream().map(RunView::from).toList();
            case TAGS -> query("from RegistryTag where repositoryId=:id order by tag", Tag.class, repo, page)
                    .stream().map(t -> new TagView(t.tag, t.digest, t.lastSeenAt, t.changedAt)).toList();
            case MANIFESTS -> query("from RegistryManifest where repositoryId=:id order by id desc", StoredManifest.class, repo, page)
                    .stream().map(m -> new ManifestView(JSON.readValue(m.descriptors, OciInventory.Manifest.class), m.verifiedAt)).toList();
            case MATCHES -> query("from RegistryMatch where repositoryId=:id order by checkedAt desc, id desc", Match.class, repo, page)
                    .stream().map(m -> new MatchView(m.localImageId, m.digest,
                            JSON.readValue(m.evidence, RegistryReconciliation.Evidence.class), m.checkedAt)).toList();
        };
    }

    private <T> List<T> query(String hql, Class<T> type, Long id, int page) {
        return db.createQuery(hql, type).setParameter("id", id).setFirstResult(page * 20).setMaxResults(20).getResultList();
    }
}
