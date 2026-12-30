package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import java.net.URI;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;
import org.springframework.http.HttpHeaders;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** One bounded operation owns this cache. No credential or token survives into a later run. */
final class RegistrySession {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern PARAM = Pattern.compile("([a-zA-Z]+)=\"([^\"\\\\\\p{Cntrl}]*)\"(?:,\\s*|$)");
    private final OutboundConnectionGuard guard;
    private final RegistryProvider provider;
    private final URI origin;
    private final boolean privateApproved;
    boolean authenticated;
    private final String method;
    private final String username;
    private final String secret;
    private final Map<String, Cached> cache = new HashMap<>();

    RegistrySession(OutboundConnectionGuard guard, RegistryProvider provider, String endpoint,
                    boolean privateApproved, String method, String username, String secret) {
        this.guard = guard;
        this.provider = provider;
        this.origin = URI.create(endpoint);
        provider.validate(origin, null, method);
        if ("http".equals(origin.getScheme()) && !privateApproved) throw new RegistryFailure("ACCESS_DENIED");
        this.privateApproved = privateApproved;
        this.method = method;
        this.username = username;
        this.secret = secret;
    }

    private record Cached(String value, Instant expires) {
        @Override public String toString() { return "[redacted]"; }
    }

    record Reply(int code, HttpHeaders headers, byte[] bytes) {
        @Override public String toString() { return "HTTP " + code; }

        JsonNode json() {
            try {
                return JSON.readTree(bytes);
            } catch (RuntimeException e) {
                throw new RegistryFailure("INVALID_RESPONSE");
            }
        }

        Reply check() {
            if (code != 200) throw RegistryFailure.status(code, headers.getFirst("Retry-After"));
            return this;
        }
    }

    Reply directory(URI target) {
        if (provider.directory == null || !target.toString().startsWith(provider.directory + "/")) {
            throw new RegistryFailure("UNSAFE_DIRECTORY");
        }
        return request(target, null, false, false).check();
    }

    Reply get(String path, String scope, boolean manifest) {
        URI target = origin.resolve(path);
        if (!target.toString().startsWith(origin + "/") || !target.getRawPath().startsWith("/v2/")) {
            throw new RegistryFailure("UNSAFE_DESTINATION");
        }
        Cached cached = cache.get(scope);
        String token = cached != null && cached.expires.isAfter(Instant.now()) ? cached.value : null;
        Reply reply = request(target, token, false, manifest);
        if (reply.code != 401 || "http".equals(origin.getScheme())) return reply.check();
        cache.remove(scope);
        var challenges = reply.headers.getOrEmpty(HttpHeaders.WWW_AUTHENTICATE);
        if (challenges.size() != 1) throw new RegistryFailure("AUTHENTICATION_REQUIRED");
        String challenge = challenges.getFirst();
        if (challenge.regionMatches(true, 0, "Basic ", 0, 6) && "BASIC".equals(method)) {
            return request(target, null, true, manifest).check();
        }
        if (!challenge.regionMatches(true, 0, "Bearer ", 0, 7)) throw new RegistryFailure("AUTHENTICATION_REQUIRED");
        Map<String, String> params = parameters(challenge.substring(7).trim());
        URI realm;
        try {
            realm = URI.create(params.getOrDefault("realm", ""));
        } catch (IllegalArgumentException invalid) {
            throw new RegistryFailure("UNSAFE_REALM");
        }
        if (!provider.permitsRealm(origin, realm)) throw new RegistryFailure("UNSAFE_REALM");
        String service = params.get("service");
        if (service != null && !service.matches("[a-zA-Z0-9._:-]{1,255}")) throw new RegistryFailure("INVALID_SERVICE");
        if (params.containsKey("scope") && !scope.equals(params.get("scope"))) throw new RegistryFailure("INVALID_SCOPE");
        if ("BEARER".equals(method)) return request(target, secret, false, manifest).check();

        var builder = UriComponentsBuilder.fromUri(realm);
        if (service != null) builder.queryParam("service", service);
        if (!scope.isEmpty()) builder.queryParam("scope", scope);
        JsonNode response = request(builder.build().encode().toUri(), null, "BASIC".equals(method), false).check().json();
        token = response.path("token").asString(response.path("access_token").asString(""));
        if (!token.matches("[A-Za-z0-9._~+/=-]{1,16384}")) throw new RegistryFailure("INVALID_TOKEN");
        int seconds = Math.min(300, response.path("expires_in").asInt(60));
        if (seconds > 10) cache.put(scope, new Cached(token, Instant.now().plusSeconds(seconds - 10)));
        return request(target, token, false, manifest).check();
    }

    static Map<String,String> parameters(String raw) {
        Map<String,String> result = new HashMap<>();
        var matcher = PARAM.matcher(raw);
        int at = 0;
        while (matcher.region(at, raw.length()).lookingAt()) {
            if (result.put(matcher.group(1), matcher.group(2)) != null) throw new RegistryFailure("INVALID_CHALLENGE");
            at = matcher.end();
        }
        if (at != raw.length() || raw.endsWith(",")) throw new RegistryFailure("INVALID_CHALLENGE");
        return result;
    }

    private Reply request(URI target, String token, boolean basic, boolean manifest) {
        try {
            String base = target.getScheme() + "://" + target.getRawAuthority();
            var client = guard.buildSecureRestClient(base, privateApproved && base.equals(origin.toString()));
            return client.get().uri(target).headers(headers -> {
                headers.set(HttpHeaders.ACCEPT_ENCODING, "identity");
                headers.set(HttpHeaders.ACCEPT, manifest ? ContainerRegistryClient.OCI_ACCEPT : "application/json");
                if (basic) headers.setBasicAuth(username, secret);
                else if (token != null) headers.setBearerAuth(token);
            }).exchange((req, res) -> {
                int code = res.getStatusCode().value();
                HttpHeaders headers = res.getHeaders();
                if (code != 200) return new Reply(code, headers, new byte[0]);
                if (basic || token != null && !"ANONYMOUS".equals(method)) authenticated = true;
                if (headers.getOrEmpty(HttpHeaders.CONTENT_ENCODING).stream().anyMatch(v -> !"identity".equalsIgnoreCase(v))) {
                    throw new RegistryFailure("INVALID_ENCODING");
                }
                int limit = manifest ? 4194304 : 1048576;
                byte[] bytes = res.getBody().readNBytes(limit + 1);
                if (bytes.length > limit) throw new RegistryFailure("RESPONSE_TOO_LARGE");
                return new Reply(code, headers, bytes);
            });
        } catch (RegistryFailure failure) {
            throw failure;
        } catch (RuntimeException ex) {
            for (Throwable t = ex; t != null; t = t.getCause()) {
                if (t instanceof SSLException) throw new RegistryFailure("TLS_FAILURE");
            }
            throw new RegistryFailure("NETWORK_UNAVAILABLE");
        }
    }
}
