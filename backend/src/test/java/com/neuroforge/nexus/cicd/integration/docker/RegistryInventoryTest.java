package com.neuroforge.nexus.cicd.integration.docker;

import static com.neuroforge.nexus.cicd.integration.docker.RegistryInventoryService.*;
import static com.neuroforge.nexus.cicd.integration.docker.RegistryTransportTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.repository.ProviderConnectionRepository;
import com.neuroforge.nexus.cicd.security.*;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.neuroforge.nexus.domain.*;
import com.neuroforge.nexus.repository.UserRepository;
import java.net.URI;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@DataJpaTest(showSql = false, properties = {
    "spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.properties.hibernate.default_schema=PUBLIC", "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.url=jdbc:h2:mem:registry-runs;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({RegistryInventoryService.class, RegistryReconciliation.class, DockerProvenanceService.class,
        ProviderConnectionService.class, CicdAccessService.class, CicdAuditService.class, CredentialEncryptionService.class})
class RegistryInventoryTest {
    @MockitoBean OutboundConnectionGuard guard;
    @MockitoBean ContainerRegistryClient client;
    @MockitoBean com.neuroforge.nexus.cicd.integration.github.GitHubApiClient github;
    @Autowired RegistryInventoryService service;
    @Autowired UserRepository users;
    @Autowired ProviderConnectionService lifecycle;
    @Autowired ProviderConnectionRepository connections;
    @Autowired DataSource db;

    @org.springframework.boot.test.context.TestConfiguration
    static class TestKeys {
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        CicdProperties fixtureProperties() {
            CicdProperties p = new CicdProperties();
            p.setCredentialEncryptionKey(Base64.getEncoder().encodeToString(new byte[32]));
            return p;
        }
    }

    @Test void migrationKeepsLegacyRecordsAndEnforcesTagIdentity() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:registry-schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        var sql = new JdbcTemplate(ds);
        sql.execute("create table cicd_provider_connections(id bigint primary key, provider_type varchar(40))");
        sql.execute("create table docker_local_images(id bigint primary key)");
        sql.execute("insert into cicd_provider_connections values(1,'JENKINS'),(2,'DOCKER_REGISTRY')");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V21__oci_registry_inventory.sql")).execute(ds);
        assertEquals(2, sql.queryForObject("select count(*) from cicd_provider_connections where registry_generation=1", Integer.class));
        sql.execute("insert into registry_repositories values(default,2,'team/app','UNKNOWN','UNKNOWN',now(),now(),null)");
        sql.update("insert into registry_manifests values(default,1,?,'{}',now())", CONFIG);
        String insert = "insert into registry_tags values(default,1,?,?,now(),now())";
        sql.update(insert, "latest", CONFIG);
        sql.update(insert, "stable", CONFIG);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> sql.update(insert, "latest", CONFIG));
    }

    @Test void anonymousLoopbackRegistrationRequiresApprovalBeforeProbe() {
        var admin = administrator("0002");
        var request = JSON.readValue("""
                {"name":"Neuroforge Local Registry","kind":"OCI_GENERIC","endpoint":"http://localhost:5000",
                 "method":"ANONYMOUS","namespace":"","privateHost":false,"secret":null,"username":null}
                """, RegistryController.Registration.class);
        var endpoint = request.endpoint();
        when(guard.validateDestination(eq(endpoint), anyBoolean())).thenCallRealMethod();
        var profile = service.register(admin, request);
        assertTrue(profile.privateHost());
        assertEquals("PENDING_APPROVAL", profile.status());
        assertNull(profile.namespace());
        assertNull(connections.findById(profile.id()).orElseThrow().encryptedCredentials);
        var probe = new RegistryController.Request(Operation.PROBE, null, null, null);
        assertThrows(ResponseStatusException.class, () -> service.collect(admin, profile.id(), probe));
        verifyNoInteractions(client);
        lifecycle.approve(admin, profile.id(), true);
        service.configure(admin, profile.id(), "");
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(endpoint + "/v2/")).andExpect(headerDoesNotExist("Authorization")).andRespond(withSuccess());
        when(guard.buildSecureRestClient(endpoint, true)).thenReturn(builder.build());
        var realClient = new ContainerRegistryClient(guard, lifecycle);
        when(client.inventory(any())).thenAnswer(i -> realClient.inventory(i.getArgument(0)));
        assertEquals("SUCCEEDED", service.collect(admin, profile.id(), probe).status());
        assertTrue(connections.findById(profile.id()).orElseThrow().lastHealthMessage.contains("Loopback HTTP"));
        server.verify();
    }

    @Test void httpsRegistrationsPreserveProviderAndAuthentication() {
        var admin = administrator("0003");
        when(guard.validateDestination(anyString(), eq(false))).thenAnswer(i -> URI.create(i.getArgument(0)));
        for (var kind : RegistryProvider.values()) {
            String endpoint = kind.host == null ? ORIGIN : "https://" + kind.host;
            for (String method : List.of("ANONYMOUS", "BASIC", "BEARER")) {
                var profile = service.register(admin, new RegistryController.Registration(kind.name() + method,
                        kind, endpoint, "", method, method.equals("BASIC") ? "reader" : null,
                        method.equals("ANONYMOUS") ? null : "fixture", false));
                assertEquals(kind.name(), profile.kind());
                assertEquals(method, profile.method());
                assertEquals("ACTIVE", profile.status());
                assertNull(profile.namespace());
            }
        }
    }

    @Test void rejectsUnsafeHttpProfilesBeforePersistence() {
        var admin = administrator("0004");
        for (String method : List.of("BASIC", "BEARER")) {
            var request = new RegistryController.Registration("unsafe", RegistryProvider.OCI_GENERIC,
                    "http://localhost:5000", "", method, method.equals("BASIC") ? "reader" : null, "fixture", true);
            assertEquals("INVALID_PROFILE", assertThrows(RegistryFailure.class, () -> service.register(admin, request)).category);
        }
        for (String endpoint : List.of("http://registry.example:5000", "http://localhost:5000/path",
                "http://user@localhost:5000", "http://localhost:5000?query", "http://localhost:5000#fragment")) {
            var request = new RegistryController.Registration("unsafe", RegistryProvider.OCI_GENERIC,
                    endpoint, "", "ANONYMOUS", null, null, true);
            assertEquals("INVALID_PROFILE", assertThrows(RegistryFailure.class, () -> service.register(admin, request)).category);
        }
        verifyNoInteractions(guard);
    }

    private UserAccount administrator(String number) {
        var actor = new UserAccount();
        actor.userId = "ADMIN_" + number;
        actor.keycloakSubject = "registry-admin-" + number;
        actor.name = "Test";
        actor.email = "registry" + number + "@example.test";
        actor.role = AppRole.ADMIN;
        actor.employmentStatus = EmploymentStatus.ACTIVE;
        actor.credentialStatus = CredentialStatus.ACTIVE;
        return users.save(actor);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void lifecycleRechecksAuthorityAndGenerationAndPreservesPartialScans(CapturedOutput output) {
        var admin = administrator("0001");
        var reader = new UserAccount();
        reader.role = AppRole.DEVELOPER;
        assertThrows(ResponseStatusException.class, () -> service.list(reader));
        assertThrows(ResponseStatusException.class, () -> service.page(reader, 1L, 2L, Section.MANIFESTS, 0));
        when(guard.validateDestination(ORIGIN, false)).thenReturn(URI.create(ORIGIN));
        var registration = new RegistryController.Registration("one", RegistryProvider.OCI_GENERIC,
                ORIGIN, null, "BASIC", "fixture", "private-value", false);
        assertFalse(registration.toString().contains("private-value"));
        var c = service.register(admin, registration);
        assertFalse(JSON.writeValueAsString(c).contains("private-value"));
        var repo = service.add(admin, c.id(), "team/app");
        assertThrows(ResponseStatusException.class, () -> service.page(admin, c.id() + 1, repo.id(), Section.TAGS, 0));
        var request = new RegistryController.Request(Operation.TAGS, repo.id(), null, null);
        var session = mock(RegistrySession.class);
        var tagPage = reply("application/json", "{\"tags\":[\"latest\",\"stable\"]}");
        var first = manifest("a");
        var second = manifest("b");
        when(session.get(contains("tags/list"), anyString(), eq(false))).thenReturn(tagPage);
        when(session.get(contains("manifests/"), anyString(), eq(true))).thenReturn(first);
        when(client.inventory(any())).thenAnswer(i -> new OciInventory(RegistryProvider.OCI_GENERIC, session, ORIGIN, null));
        var bad = reply(TYPE + "; param=fixture-parameter", "fixture-body");
        bad.headers().set("Authorization", "Bearer fixture-token");
        bad.headers().set("Docker-Content-Digest", "https://user:fixture-password@example.test/?key=fixture-key");
        when(session.get(contains("manifests/"), anyString(), eq(true))).thenReturn(bad, first);
        var failure = service.collect(admin, c.id(), request);
        assertEquals("FAILED", failure.status());
        assertEquals("INTEGRITY_FAILURE", failure.error());
        assertEquals(0, failure.observed());
        assertEquals(1, failure.failed());
        assertEquals(failure.correlationId(), ((RunView) service.page(admin, c.id(), null, Section.RUNS, 0)
                .getFirst()).correlationId());
        var warnings = output.getAll().lines().filter(line -> line.contains("OCI INTEGRITY_FAILURE")).toList();
        assertEquals(1, warnings.size());
        String warning = warnings.getFirst();
        for (String field : List.of("correlationId=" + failure.correlationId(), "stage=TAG_MANIFEST",
                "repository=team/app", "reference=latest", "contentType=" + TYPE, "returnedDigest=[redacted]",
                "exception=IllegalArgumentException", "reason=DIGEST_MISMATCH")) {
            assertTrue(warning.contains(field), field);
        }
        for (String forbidden : List.of("Authorization", "Bearer ", "fixture-", "private-value", "https://",
                "Registry manifest digest mismatch")) {
            assertFalse(warning.contains(forbidden));
        }
        assertFalse(JSON.writeValueAsString(failure).contains("DIGEST_MISMATCH"));
        assertEquals("SUCCEEDED", service.collect(admin, c.id(), request).status());
        assertEquals(2, service.page(admin, c.id(), repo.id(), Section.TAGS, 0).size());
        assertEquals(1, service.page(admin, c.id(), repo.id(), Section.MANIFESTS, 0).size());
        when(session.get(contains("manifests/"), anyString(), eq(true))).thenReturn(second, second)
                .thenThrow(new RegistryFailure("RATE_LIMITED", 45));
        var partial = service.collect(admin, c.id(), request);
        assertEquals("PARTIAL", partial.status());
        assertEquals(45, partial.retrySeconds());
        var tags = service.page(admin, c.id(), repo.id(), Section.TAGS, 0);
        assertNotEquals(((TagView) tags.getFirst()).digest(), ((TagView) tags.getLast()).digest());
        assertEquals(2, new JdbcTemplate(db).queryForObject(
                "select count(*) from audit_logs where correlation_id=? and action like 'REGISTRY_DISCOVERY_%'",
                Integer.class, partial.correlationId()));
        doAnswer(i -> {
            lifecycle.rotateCredentials(admin, c.id(), "replacement", null);
            return tagPage;
        }).when(session).get(contains("tags/list"), anyString(), eq(false));
        assertEquals("CANCELLED", service.collect(admin, c.id(), request).status());
        assertEquals(2, connections.findById(c.id()).orElseThrow().registryCredentialGeneration);
        lifecycle.revoke(admin, c.id());
        assertNull(connections.findById(c.id()).orElseThrow().encryptedCredentials);
        assertThrows(ResponseStatusException.class, () -> service.collect(admin, c.id(), request));
    }

    private RegistrySession.Reply manifest(String value) {
        return reply(TYPE, "{\"schemaVersion\":2,\"config\":{\"digest\":\"sha256:" + value.repeat(64)
                + "\",\"mediaType\":\"application/json\",\"size\":12},\"layers\":[]}");
    }
}
