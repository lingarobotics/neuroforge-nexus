package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.integration.docker.RegistryFailure.Stage;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.JsonNode;

final class OciInventory {
    private static final Pattern NEXT = Pattern.compile("<([^>]+)>;\\s*rel=\"?next\"?");
    private final RegistryProvider provider;
    private final RegistrySession session;
    private final String origin;
    private final String namespace;
    private final Set<String> visited = new HashSet<>();
    private record Verified(Manifest manifest, String digestHeader) {}
    private final Map<String, Verified> verified = new LinkedHashMap<>();
    final Set<String> repositories = new LinkedHashSet<>();
    final Map<String, String> tags = new LinkedHashMap<>();

    String continuation;
    int pages;

    OciInventory(RegistryProvider provider, RegistrySession session, String origin, String namespace) {
        this.provider = provider;
        this.session = session;
        this.origin = origin;
        this.namespace = namespace;
    }

    record Descriptor(String kind, String digest, String mediaType, long size, String os, String architecture, String variant) {}
    record Manifest(String digest, String mediaType, long manifestBytes, Descriptor config,
                    List<Descriptor> layers, List<Descriptor> children, String revision) {}

    Collection<Manifest> manifests() { return verified.values().stream().map(Verified::manifest).toList(); }

    void probe() { session.get("/v2/", "", false); }

    String health() {
        if (origin.startsWith("http://")) return "Loopback HTTP reachable. Repository access untested.";
        return session.authenticated ? "HTTPS verified. Authentication accepted. Repository access untested."
                : "HTTPS verified. Public probe succeeded. Credentials and repository access untested.";
    }

    void collect(String repo) {
        boolean directory = repo == null && provider.directory != null;
        String base = directory ? provider.directory : origin;
        String first = repo == null ? provider.catalog(namespace) : "/v2/" + path(repo) + "/tags/list?n=50";
        String scope = repo == null ? "registry:catalog:*" : "repository:" + repo + ":pull";
        URI current = URI.create(base + first);
        do {
            if (!visited.add(current.toString())) throw new RegistryFailure("REPEATED_CURSOR");
            if (pages >= 10) throw new RegistryFailure("PAGE_LIMIT");
            var response = directory ? session.directory(current) : session.get(current.getRawPath() + "?" + current.getRawQuery(), scope, false);
            var body = response.json();
            JsonNode rows = repo == null ? provider.rows(body) : body.path("tags");
            if (!rows.isArray() && !(repo != null && rows.isNull())) throw new RegistryFailure("INVALID_PAGE");
            pages++;
            for (var row : rows) {
                if (repositories.size() >= 500 || tags.size() >= 100) throw new RegistryFailure("ITEM_LIMIT");
                if (repo == null) {
                    String name = directory ? namespace + "/" + row.path("name").asString("") : row.asString("");
                    if (namespace == null || name.startsWith(namespace + "/")) repositories.add(path(name));
                } else {
                    String tag = row.asString("");
                    if (!tag.matches("[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,127}")) throw new RegistryFailure("INVALID_TAG");
                    Manifest tagged = fetch(repo, tag);
                    Manifest immutable = immutable(repo, tagged.digest);
                    if (!tagged.mediaType.equals(immutable.mediaType)) {
                        throw new RegistryFailure(new RegistryFailure.Integrity(Stage.IMMUTABLE_DIGEST_MANIFEST,
                                repo, tag, immutable.mediaType, verified.get(tagged.digest).digestHeader,
                                tagged.digest, immutable.digest, tagged.mediaType, "TAG_DIGEST_MEDIA_TYPE_DISAGREEMENT"), null);
                    }
                    tags.put(tag, immutable.digest);
                }
            }
            String next = null;
            for (String link : response.headers().getOrEmpty(HttpHeaders.LINK)) {
                var matcher = NEXT.matcher(link);
                if (matcher.find()) {
                    if (next != null) throw new RegistryFailure("INVALID_CURSOR");
                    next = matcher.group(1);
                    if (matcher.find()) throw new RegistryFailure("INVALID_CURSOR");
                } else if (link.contains("next")) throw new RegistryFailure("INVALID_CURSOR");
            }
            if (directory && provider == RegistryProvider.DOCKER_HUB) next = body.path("next").asString(null);
            if (directory && provider == RegistryProvider.QUAY && body.hasNonNull("next_page")) {
                String page = body.path("next_page").asString("");
                if (!page.matches("[A-Za-z0-9_=-]{1,256}")) throw new RegistryFailure("INVALID_CURSOR");
                next = first + "&next_page=" + page;
            }
            continuation = next == null ? null : "page " + (pages + 1);
            current = next == null ? null : continuation(URI.create(base + first), next);
        } while (current != null);
    }

    static URI continuation(URI first, String next) {
        try {
            URI uri = first.resolve(next.startsWith("?") ? first.getRawPath() + next : next);
            String query = uri.getRawQuery();
            if (!first.getScheme().equals(uri.getScheme()) || !first.getRawAuthority().equals(uri.getRawAuthority())
                    || !first.getRawPath().equals(uri.getRawPath()) || uri.getRawFragment() != null
                    || query == null || !query.matches("[A-Za-z0-9%_./=+&~-]{1,1024}")) throw new IllegalArgumentException();
            Set<String> keys = new HashSet<>();
            for (String pair : query.split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length != 2 || !keys.add(kv[0])) throw new IllegalArgumentException();
                switch (kv[0]) {
                    case "n", "per_page", "page_size" -> {
                        if (!kv[1].matches("[1-9][0-9]?") || Integer.parseInt(kv[1]) > 50) throw new IllegalArgumentException();
                    }
                    case "page", "last", "next_page", "before", "after" -> { }
                    case "package_type", "namespace", "public" -> {
                        if (!Arrays.asList(first.getRawQuery().split("&")).contains(pair)) throw new IllegalArgumentException();
                    }
                    default -> throw new IllegalArgumentException();
                }
            }
            return uri;
        } catch (IllegalArgumentException ex) {
            throw new RegistryFailure("INVALID_CURSOR");
        }
    }

    static String path(String repo) {
        try {
            return ContainerRegistryClient.repositoryPath(repo);
        } catch (RuntimeException invalid) {
            throw new RegistryFailure("INVALID_REPOSITORY");
        }
    }

    Manifest immutable(String repo, String digest) {
        if (!digest.matches("sha256:[0-9a-f]{64}")) throw new RegistryFailure("INVALID_DIGEST");
        Manifest root = load(repo, digest, Stage.IMMUTABLE_DIGEST_MANIFEST);
        for (Descriptor child : root.children) {
            Manifest platform = load(repo, child.digest, Stage.CHILD_MANIFEST);
            if (!platform.children.isEmpty() || !platform.mediaType.equals(child.mediaType)
                    || child.size != platform.manifestBytes) throw new RegistryFailure("INVALID_DESCRIPTOR");
        }

        return root;
    }

    private Manifest load(String repo, String digest, Stage stage) {
        if (verified.containsKey(digest)) return verified.get(digest).manifest;
        if (verified.size() >= 128) throw new RegistryFailure("MANIFEST_LIMIT");
        var response = request(repo, digest);
        Manifest manifest = parse(repo, digest, stage, response);
        verified.put(digest, new Verified(manifest, response.headers().getFirst("Docker-Content-Digest")));
        return manifest;
    }

    private RegistrySession.Reply request(String repo, String ref) {
        return session.get("/v2/" + path(repo) + "/manifests/" + ref, "repository:" + repo + ":pull", true);
    }

    Manifest fetch(String repo, String ref) {
        return parse(repo, ref, stage(ref), request(repo, ref));
    }

    private static Stage stage(String ref) {
        return ref.startsWith("sha256:") ? Stage.IMMUTABLE_DIGEST_MANIFEST : Stage.TAG_MANIFEST;
    }

    static Manifest parse(String ref, RegistrySession.Reply response) {
        return parse(null, ref, stage(ref), response);
    }

    private static Manifest parse(String repo, String ref, Stage stage, RegistrySession.Reply response) {
        var headers = response.headers();
        if (headers.getOrEmpty("Docker-Content-Digest").size() > 1
                || headers.getOrEmpty(HttpHeaders.CONTENT_TYPE).size() != 1) throw new RegistryFailure("INVALID_HEADERS");
        ContainerRegistryClient.ManifestResult result;
        try {
            result = ContainerRegistryClient.verifyManifest(ref, headers.getFirst(HttpHeaders.CONTENT_TYPE),
                    headers.getFirst("Docker-Content-Digest"), response.bytes());
        } catch (IllegalArgumentException ex) {
            // Only fixed verifier reasons may reach the log, even if future messages contain remote input.
            String reason = switch (ex.getMessage()) {
                case "Unsupported manifest response" -> "UNSUPPORTED_MANIFEST_RESPONSE";
                case "Registry manifest digest mismatch" -> "DIGEST_MISMATCH";
                case "Invalid manifest document" -> "INVALID_MANIFEST_JSON";
                case "Invalid manifest representation" -> "INVALID_MANIFEST_REPRESENTATION";
                case null, default -> "VERIFIER_REJECTED";
            };
            String header = headers.getFirst("Docker-Content-Digest");
            throw new RegistryFailure(new RegistryFailure.Integrity(stage, repo, ref,
                    headers.getFirst(HttpHeaders.CONTENT_TYPE), header, stage == Stage.TAG_MANIFEST ? header : ref,
                    ContainerRegistryClient.manifestDigest(response.bytes()), null, reason), ex);
        }
        var body = response.json();
        boolean index = result.mediaType().contains("index") || result.mediaType().contains("manifest.list");
        var children = new ArrayList<Descriptor>();
        var layers = new ArrayList<Descriptor>();
        if (index && body.path("manifests").isEmpty()) throw new RegistryFailure("INVALID_INDEX");
        if (body.path("manifests").size() > 64 || body.path("layers").size() > 512) throw new RegistryFailure("DESCRIPTOR_LIMIT");
        if (index) body.path("manifests").forEach(d -> children.add(descriptor("MANIFEST", d)));
        else body.path("layers").forEach(d -> layers.add(descriptor("LAYER", d)));
        String revision = body.path("annotations").path("org.opencontainers.image.revision").asString("");
        return new Manifest(result.digest(), result.mediaType(), result.sizeBytes(),
                index ? null : descriptor("CONFIG", body.path("config")), layers, children,
                revision.matches("[0-9a-f]{7,64}") ? revision : null);
    }

    private static Descriptor descriptor(String kind, JsonNode node) {
        String digest = node.path("digest").asString("");
        String type = node.path("mediaType").asString("");
        long size = node.path("size").asLong(-1);
        if (!digest.matches("sha256:[0-9a-f]{64}") || !type.matches("[a-zA-Z0-9./+_-]{1,255}")
                || !node.path("size").isIntegralNumber() || size < 0) throw new RegistryFailure("INVALID_DESCRIPTOR");
        var platform = node.path("platform");
        return new Descriptor(kind, digest, type, size, field(platform, "os"), field(platform, "architecture"), field(platform, "variant"));
    }

    private static String field(JsonNode node, String key) {
        String value = node.path(key).asString(null);
        if (value != null && !value.matches("[A-Za-z0-9._-]{1,64}")) throw new RegistryFailure("INVALID_PLATFORM");
        return value;
    }
}
