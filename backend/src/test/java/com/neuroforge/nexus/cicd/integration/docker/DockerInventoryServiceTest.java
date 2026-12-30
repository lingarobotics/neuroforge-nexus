package com.neuroforge.nexus.cicd.integration.docker;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.DockerCollectionRun.CollectionStatus;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.DockerEventRecord;
import com.neuroforge.nexus.cicd.repository.*;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import com.neuroforge.nexus.cicd.security.CredentialEncryptionService;
import com.neuroforge.nexus.domain.*;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@DataJpaTest(showSql = false, properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=PUBLIC",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.url=jdbc:h2:mem:docker-inventory;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DockerInventoryServiceTest {
    @Autowired UserRepository users;
    @Autowired DockerEngineConnectionRepository connections;
    @Autowired DockerEngineIncarnationRepository incarnations;
    @Autowired DockerContainerRepository containers;
    @Autowired DockerLocalImageRepository images;
    @Autowired DockerCollectionRunRepository runs;
    @Autowired DockerEngineMetricSampleRepository metrics;
    @Autowired DockerLifecycleEventRepository events;
    @Autowired TransactionTemplate tx;
    @Autowired DataSource dataSource;

    @Test
    void fingerprintsAreBoundedDeterministicAndUnambiguous() {
        String action = "操作:".repeat(500);
        String hash = fingerprint("abc", action);
        assertTrue(hash.matches("[0-9a-f]{64}"));
        assertEquals(hash, fingerprint("abc", action));
        assertNotEquals(hash, fingerprint("abc", action + "x"));
        assertNotEquals(fingerprint("a:b", "c"), fingerprint("a", "b:c"));
        assertNotEquals(fingerprint("a", null), fingerprint("a", "null"));
    }

    private String fingerprint(String id, String action) {
        return DockerInventoryService.eventFingerprint(
                new DockerEventRecord(Instant.EPOCH, null, "container", id, action, Map.of()));
    }

    @Test
    void failedInventoryRollsBackThenMigrationAllowsReplayWithoutDuplicates() {
        Long engineId = createEngine();
        DockerEngineClient client = mock(DockerEngineClient.class);
        when(client.getVersion(any())).thenReturn(Map.of(
                "Version", "29.10.1", "ApiVersion", "1.57", "MinAPIVersion", "1.43"));
        when(client.getInfo(any(), eq("1.47"))).thenReturn(Map.of("ID", "daemon"));
        when(client.listContainers(any(), eq("1.47"), eq(true))).thenReturn(
                List.of(Map.of("Id", "c".repeat(64), "State", "exited")));
        String action = "exec_start: " + "x".repeat(135);
        when(client.events(any(), eq("1.47"), any(), any())).thenReturn(
                List.of(event("start"), event(action)));
        DockerInventoryService service = new DockerInventoryService(connections, incarnations, containers,
                images, runs, metrics, events, new DockerEngineReaderFactory(client), client,
                mock(DockerMetricsService.class), mock(CredentialEncryptionService.class),
                mock(CicdAccessService.class), mock(CicdAuditService.class), tx);

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("ALTER TABLE docker_lifecycle_events ALTER COLUMN action TYPE VARCHAR(1)");
        var failed = runs.findById(service.collectInventoryAndStats(engineId).id).orElseThrow();
        assertEquals(CollectionStatus.FAILED, failed.status);
        assertEquals("Collection failed: DataIntegrityViolationException", failed.safeFailureMessage);
        assertNull(failed.engineIncarnationId);
        assertNull(connections.findById(engineId).orElseThrow().lastSuccessfulInventoryAt);
        assertEquals(0, incarnations.count());
        assertEquals(0, containers.count());
        assertEquals(0, events.count());

        new ResourceDatabasePopulator(new ClassPathResource(
                "db/migration/V20__docker_lifecycle_event_action_text.sql")).execute(dataSource);
        var success = service.collectInventoryAndStats(engineId);
        assertEquals(CollectionStatus.SUCCEEDED, success.status);
        assertEquals(1, success.itemsObserved);
        assertNotNull(connections.findById(engineId).orElseThrow().lastSuccessfulInventoryAt);
        assertEquals(2, events.count());
        var saved = events.findAll().stream()
                .filter(e -> "exec".equals(e.action) || "start".equals(e.action))
                .findFirst().orElseThrow();
        assertEquals(64, saved.eventFingerprint.length());
        // Isolate the second V19 failure independently of action width.
        String oversized = "1700000000000:container:" + "c".repeat(64) + ":" + action;
        assertEquals(236, oversized.length());
        var overflow = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE docker_lifecycle_events SET event_fingerprint=? WHERE id=?", oversized, saved.id));
        assertEquals("22001", assertInstanceOf(java.sql.SQLException.class, overflow.getCause()).getSQLState());
        assertTrue(saved.sanitizedAttributes.contains("com.neuroforge.service"));
        assertTrue(saved.sanitizedAttributes.contains("org.opencontainers.image.revision"));
        assertFalse(saved.sanitizedAttributes.contains("filtered"));

        // Replay a mixed window containing one legacy key and one new key.
        String legacy = "1700000000000:container:" + "c".repeat(64) + ":start";
        assertEquals(1, jdbc.update("UPDATE docker_lifecycle_events SET event_fingerprint=? WHERE action='start'", legacy));
        assertEquals(CollectionStatus.SUCCEEDED, service.collectInventoryAndStats(engineId).status);
        assertEquals(2, events.count());
        assertEquals(2, metrics.count());
    }

    private Map<String, Object> event(String action) {
        return Map.of("Type", "container", "time", 1700000000L, "Action", action,
                "Actor", Map.of("ID", "c".repeat(64), "Attributes", Map.of(
                        "com.neuroforge.service", "api", "org.opencontainers.image.revision", "abc",
                        "private", "filtered")));
    }

    private Long createEngine() {
        UserAccount user = new UserAccount();
        user.userId = "EMPLOYEE_0002";
        user.keycloakSubject = "inventory-test";
        user.name = "Test";
        user.email = "inventory@example.test";
        user.role = AppRole.DEVELOPER;
        user.employmentStatus = EmploymentStatus.ACTIVE;
        user.credentialStatus = CredentialStatus.ACTIVE;
        DockerEngineConnection engine = new DockerEngineConnection();
        engine.createdBy = users.save(user);
        engine.name = "test";
        engine.endpointUrl = "https://localhost:9443";
        engine.approvedDestination = engine.endpointUrl;
        engine.status = ConnectionStatus.ACTIVE;
        engine.hostApproved = true;
        return connections.save(engine).id;
    }
}
