package com.neuroforge.nexus.cicd.integration.docker;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.neuroforge.nexus.cicd.domain.DockerLocalImage;
import com.neuroforge.nexus.cicd.domain.DockerImageArtifactLink.VerificationStatus;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class RegistryTransportTest {
    static final String ORIGIN = "https://registry.example";
    static final String TYPE = "application/vnd.oci.image.manifest.v1+json";
    static final String CONFIG = "sha256:" + "a".repeat(64);
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final OutboundConnectionGuard guard = mock(OutboundConnectionGuard.class);

    private RegistrySession session(String method) {
        when(guard.buildSecureRestClient(ORIGIN, false)).thenReturn(builder.build());
        return new RegistrySession(guard, RegistryProvider.OCI_GENERIC, ORIGIN, false, method, "fixture", "example");
    }

    @Test void providersBindOnlyToApprovedOrigins() {
        for (var kind : RegistryProvider.values()) {
            String base = kind.host == null ? ORIGIN : "https://" + kind.host;
            kind.validate(URI.create(base), "team", "ANONYMOUS");
            assertTrue(kind.catalog("team").contains(kind == RegistryProvider.OCI_GENERIC ? "_catalog" : "team"));
            assertFalse(kind.permitsRealm(URI.create(base), URI.create("https://unrelated.example/token")));
            if (kind.host != null) assertThrows(RegistryFailure.class, () -> kind.validate(URI.create(ORIGIN), null, "ANONYMOUS"));
        }
        assertTrue(RegistryProvider.DOCKER_HUB.permitsRealm(URI.create("https://registry-1.docker.io"),
                URI.create("https://auth.docker.io/token")));
        assertFalse(RegistryProvider.GHCR.permitsRealm(URI.create("https://ghcr.io"), URI.create("https://auth.docker.io/token")));
        assertThrows(RegistryFailure.class, () -> RegistryProvider.OCI_GENERIC.validate(URI.create("http://localhost"), null, "ANONYMOUS"));
    }

    @Test void negotiatesBearerAndReusesOnlyUnexpiredScopedToken() {
        var session = session("BASIC");
        for (int ttl : List.of(1, 3600)) {
            server.expect(requestTo(ORIGIN + "/v2/")).andExpect(headerDoesNotExist("Authorization"))
                    .andRespond(withStatus(HttpStatus.UNAUTHORIZED).header("WWW-Authenticate",
                            "Bearer realm=\"" + ORIGIN + "/token\",service=\"registry\""));
            server.expect(requestTo(ORIGIN + "/token?service=registry")).andExpect(header("Authorization", "Basic Zml4dHVyZTpleGFtcGxl"))
                    .andRespond(withSuccess("{\"token\":\"fixture\",\"expires_in\":" + ttl + "}", MediaType.APPLICATION_JSON));
            server.expect(requestTo(ORIGIN + "/v2/")).andExpect(header("Authorization", "Bearer fixture")).andRespond(withSuccess());
        }
        server.expect(requestTo(ORIGIN + "/v2/")).andExpect(header("Authorization", "Bearer fixture")).andRespond(withSuccess());
        for (int i = 0; i < 3; i++) session.get("/v2/", "", false);
        server.verify();
    }

    @Test void hostedDirectoriesUsePublicProviderPagesOnly() {
        for (var provider : List.of(RegistryProvider.DOCKER_HUB, RegistryProvider.GHCR, RegistryProvider.QUAY)) {
            var transport = mock(RegistrySession.class);
            var page = switch (provider) {
                case GHCR -> "[{\"name\":\"app\"}]";
                case DOCKER_HUB -> "{\"results\":[{\"name\":\"app\"}],\"next\":null}";
                case QUAY -> "{\"repositories\":[{\"name\":\"app\"}]}";
                default -> throw new AssertionError();
            };
            var expected = URI.create(provider.directory + provider.catalog("team"));
            when(transport.directory(expected)).thenReturn(reply("application/json", page));
            var inventory = new OciInventory(provider, transport, "https://" + provider.host, "team");
            inventory.collect(null);
            assertEquals(Set.of("team/app"), inventory.repositories);
            verify(transport).directory(expected);
            verifyNoMoreInteractions(transport);
        }
    }

    @Test void deniesCredentialBearingLinksAndDirectTokenRedirection() {
        var session = session("BEARER");
        server.expect(requestTo(ORIGIN + "/v2/")).andExpect(headerDoesNotExist("Authorization"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .header("WWW-Authenticate", "Bearer realm=\"" + ORIGIN + "/token\""));
        server.expect(requestTo(ORIGIN + "/v2/")).andExpect(header("Authorization", "Bearer example")).andRespond(withSuccess());
        session.get("/v2/", "", false);
        assertThrows(RegistryFailure.class, () -> session.get("//elsewhere.example/v2/", "", false));
        server.verify();
    }

    @Test void basicOnlyAfterChallenge() {
        var session = session("BASIC");
        server.expect(requestTo(ORIGIN + "/v2/")).andExpect(headerDoesNotExist("Authorization"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).header("WWW-Authenticate", "Basic realm=\"public\""));
        server.expect(requestTo(ORIGIN + "/v2/")).andExpect(header("Authorization", "Basic Zml4dHVyZTpleGFtcGxl"))
                .andRespond(withSuccess());
        session.get("/v2/", "", false);
        server.verify();
    }

    @Test void rejectsOffOriginRealmAndExcessiveScopes() {
        var session = session("BASIC");
        for (String value : List.of("realm=\"https://unknown.example/token\"",
                "realm=\"" + ORIGIN + "/token\",scope=\"repository:team/app:push\"")) {
            server.expect(requestTo(ORIGIN + "/v2/")).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                    .header("WWW-Authenticate", "Bearer " + value));
        }
        assertEquals("UNSAFE_REALM", assertThrows(RegistryFailure.class, () -> session.get("/v2/", "", false)).category);
        assertEquals("INVALID_SCOPE", assertThrows(RegistryFailure.class, () -> session.get("/v2/", "", false)).category);
        server.verify();
    }

    @Test void rejectsUnsafeLinksAndRetainsPartialProgress() {
        URI first = URI.create(ORIGIN + "/v2/_catalog?n=50");
        for (String next : List.of("//evil.example/v2/_catalog?n=1", "/v2/other?n=10", "?n=500", "?url=bad")) {
            assertThrows(RegistryFailure.class, () -> OciInventory.continuation(first, next));
        }
        var inventory = new OciInventory(RegistryProvider.OCI_GENERIC, session("ANONYMOUS"), ORIGIN, null);
        for (String url : List.of(first.toString(), ORIGIN + "/v2/_catalog?n=50&last=app")) {
            server.expect(requestTo(url)).andExpect(headerDoesNotExist("Authorization"))
                    .andRespond(withSuccess("{\"repositories\":[\"team/app\"]}", MediaType.APPLICATION_JSON)
                            .header("Link", "</v2/_catalog?n=50&last=app>; rel=\"next\""));
        }
        assertEquals("REPEATED_CURSOR", assertThrows(RegistryFailure.class, () -> inventory.collect(null)).category);
        assertEquals(2, inventory.pages);
        assertEquals(Set.of("team/app"), inventory.repositories);
        server.verify();
    }

    @Test void safeRateLimitAndTlsErrors() {
        var session = session("ANONYMOUS");
        server.expect(requestTo(ORIGIN + "/v2/")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "87"));
        server.expect(requestTo(ORIGIN + "/v2/")).andRespond(withException(new SSLHandshakeException("private")));
        assertEquals(87, assertThrows(RegistryFailure.class, () -> session.get("/v2/", "", false)).retrySeconds);
        assertEquals("TLS_FAILURE", assertThrows(RegistryFailure.class, () -> session.get("/v2/", "", false)).category);
        server.verify();
    }

    static RegistrySession.Reply reply(String type, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Content-Type", type);
        return new RegistrySession.Reply(200, headers, body.getBytes(StandardCharsets.UTF_8));
    }

    @Test void immutableFailurePreservesVerifierCauseAndExactDigests() {
        var transport = mock(RegistrySession.class);
        var inventory = new OciInventory(RegistryProvider.OCI_GENERIC, transport, ORIGIN, null);
        var response = reply(TYPE, "{\"schemaVersion\":2,\"config\":{},\"layers\":[]}");
        String calculated = ContainerRegistryClient.verifyManifest("latest", TYPE, null, response.bytes()).digest();
        response.headers().set("Docker-Content-Digest", calculated);
        when(transport.get(anyString(), anyString(), eq(true))).thenReturn(response);

        var failure = assertThrows(RegistryFailure.class, () -> inventory.immutable("library/alpine", CONFIG));
        assertEquals("INTEGRITY_FAILURE", failure.category);
        assertEquals("Registry manifest digest mismatch",
                assertInstanceOf(IllegalArgumentException.class, failure.getCause()).getMessage());
        var detail = failure.integrity;
        assertEquals(RegistryFailure.Stage.IMMUTABLE_DIGEST_MANIFEST, detail.stage());
        assertEquals("library/alpine", detail.repository());
        assertEquals(CONFIG, detail.reference());
        assertEquals(CONFIG, detail.expectedDigest());
        assertEquals(calculated, detail.returnedDigest());
        assertEquals(calculated, detail.calculatedDigest());
        assertEquals("DIGEST_MISMATCH", detail.reason());
        assertTrue(inventory.manifests().isEmpty());
    }

    @Test void childFailureIdentifiesChildRatherThanParentIndex() {
        var transport = mock(RegistrySession.class);
        var inventory = new OciInventory(RegistryProvider.OCI_GENERIC, transport, ORIGIN, null);
        var index = reply("application/vnd.oci.image.index.v1+json",
                "{\"schemaVersion\":2,\"manifests\":[{\"digest\":\"" + CONFIG
                        + "\",\"mediaType\":\"" + TYPE + "\",\"size\":42}]}");
        String root = OciInventory.parse("latest", index).digest();
        when(transport.get(anyString(), anyString(), eq(true))).thenReturn(index, reply("text/html", "invalid"));
        var failure = assertThrows(RegistryFailure.class, () -> inventory.immutable("team/app", root));
        assertEquals("INTEGRITY_FAILURE", failure.category);
        assertEquals(RegistryFailure.Stage.CHILD_MANIFEST, failure.integrity.stage());
        assertEquals(CONFIG, failure.integrity.reference());
        assertEquals("text/html", failure.integrity.contentType());
        assertEquals("UNSUPPORTED_MANIFEST_RESPONSE", failure.integrity.reason());
        assertNull(failure.integrity.returnedDigest());
    }

    @Test void tagAndImmutableMediaTypesMustAgreeEvenWithIdenticalBytes() {
        var transport = mock(RegistrySession.class);
        var inventory = new OciInventory(RegistryProvider.OCI_GENERIC, transport, ORIGIN, null);
        String body = "{\"schemaVersion\":2,\"config\":{\"digest\":\"" + CONFIG
                + "\",\"mediaType\":\"application/json\",\"size\":17},\"layers\":[]}";
        String docker = "application/vnd.docker.distribution.manifest.v2+json";
        var immutable = reply(docker, body);
        String digest = OciInventory.parse("latest", immutable).digest();
        immutable.headers().set("Docker-Content-Digest", digest);
        when(transport.get(anyString(), anyString(), eq(false))).thenReturn(reply("application/json", "{\"tags\":[\"edge\"]}"));
        when(transport.get(anyString(), anyString(), eq(true))).thenReturn(reply(TYPE, body), immutable);
        var failure = assertThrows(RegistryFailure.class, () -> inventory.collect("library/alpine"));
        assertEquals("INTEGRITY_FAILURE", failure.category);
        assertEquals("TAG_DIGEST_MEDIA_TYPE_DISAGREEMENT", failure.integrity.reason());
        assertEquals("edge", failure.integrity.reference());
        assertEquals(TYPE, failure.integrity.tagMediaType());
        assertEquals(docker, failure.integrity.contentType());
        assertEquals(digest, failure.integrity.returnedDigest());
        assertEquals(digest, failure.integrity.expectedDigest());
        assertTrue(inventory.tags.isEmpty());
    }

    @Test void exactBytesAndMultiPlatformEvidence() {
        String config = "{\"digest\":\"" + CONFIG + "\",\"mediaType\":\"application/json\",\"size\":17}";
        var bytes = reply(TYPE, "{\"schemaVersion\":2,\"config\":" + config + ",\"layers\":[]}");
        var child = OciInventory.parse("latest", bytes);
        assertThrows(RegistryFailure.class, () -> OciInventory.parse(CONFIG, bytes));
        assertThrows(RegistryFailure.class, () -> OciInventory.parse("latest", reply(TYPE, "{\"schemaVersion\":2,\"config\":{},\"layers\":[]}")));
        String descriptor = "{\"digest\":\"" + child.digest() + "\",\"mediaType\":\"" + TYPE + "\",\"size\":"
                + child.manifestBytes() + ",\"platform\":{\"os\":\"linux\",\"architecture\":\"amd64\"}}";
        var index = OciInventory.parse("latest", reply("application/vnd.oci.image.index.v1+json",
                "{\"schemaVersion\":2,\"manifests\":[" + descriptor + "," + descriptor.replace("amd64", "arm64") + "]}"));
        assertEquals(2, index.children().size());
        var local = new DockerLocalImage();
        local.dockerImageId = CONFIG;
        String name = "registry.example/team/app";
        local.repoDigestsJson = "[\"" + name + "@" + index.digest() + "\"]";
        var graph = List.of(index, child);
        assertEquals(VerificationStatus.AMBIGUOUS, RegistryReconciliation.compare(local, name, index.digest(), graph).status());
        local.architecture = "amd64";
        var match = RegistryReconciliation.compare(local, name, index.digest(), graph);
        assertEquals(VerificationStatus.VERIFIED, match.status());
        assertEquals(child.digest(), match.platformDigest());
        assertEquals("linux/amd64", match.platform());
        assertEquals(VerificationStatus.SUPPORTED_BY_METADATA,
                RegistryReconciliation.compare(local, "different.example/team/app", index.digest(), graph).status());
        local.dockerImageId = index.digest();
        var rootMatch = RegistryReconciliation.compare(local, name, index.digest(), graph);
        assertEquals(VerificationStatus.VERIFIED, rootMatch.status());
        assertFalse(rootMatch.configMatch());
        assertNull(rootMatch.platformDigest());
        assertEquals(VerificationStatus.UNVERIFIED,
                RegistryReconciliation.compare(local, "other.example/team/app", index.digest(), graph).status());
        local.dockerImageId = "sha256:" + "b".repeat(64);
        assertEquals(VerificationStatus.MISMATCH, RegistryReconciliation.compare(local, name, index.digest(), graph).status());
    }
}
