package com.neuroforge.nexus.cicd.integration.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.ConnectionType;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerIdentity;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerInspection;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerQuery;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerSnapshot;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class DockerEngineReaderFactoryTest {

    @Test
    void openReaderFailsClosedForUnsupportedOrUnapprovedConnections() {
        DockerEngineClient client = mock(DockerEngineClient.class);
        DockerEngineReaderFactory factory = new DockerEngineReaderFactory(client);

        DockerEngineConnection pending = new DockerEngineConnection();
        pending.status = ConnectionStatus.PENDING_APPROVAL;
        pending.connectionType = ConnectionType.REMOTE_TLS;
        pending.tlsEnabled = true;
        pending.hostApproved = false;
        assertThrows(ResponseStatusException.class, () -> factory.openReader(pending));

        DockerEngineConnection localTcp = new DockerEngineConnection();
        localTcp.status = ConnectionStatus.ACTIVE;
        localTcp.connectionType = ConnectionType.LOCAL_TCP;
        localTcp.tlsEnabled = true;
        localTcp.hostApproved = true;
        localTcp.approvedDestination = "https://127.0.0.1:2375";
        assertThrows(ResponseStatusException.class, () -> factory.openReader(localTcp));
    }

    @Test
    void negotiatesHighestTestedApiVersionAndSanitizesInspection() {
        DockerEngineClient client = mock(DockerEngineClient.class);
        DockerEngineReaderFactory factory = new DockerEngineReaderFactory(client);

        DockerEngineConnection conn = new DockerEngineConnection();
        conn.status = ConnectionStatus.ACTIVE;
        conn.connectionType = ConnectionType.REMOTE_TLS;
        conn.tlsEnabled = true;
        conn.hostApproved = true;
        conn.approvedDestination = "https://127.0.0.1:9443";

        when(client.getVersion(conn)).thenReturn(Map.of(
                "Version", "27.3.1",
                "ApiVersion", "1.48",
                "MinAPIVersion", "1.24",
                "Os", "linux",
                "Arch", "amd64"));
        when(client.listContainers(conn, "1.47", true)).thenReturn(List.of(Map.of(
                "Id", "abc123456789",
                "Names", List.of("/nexus-api"),
                "Image", "ghcr.io/neuroforge/api:1.0",
                "ImageID", "sha256:1111111111111111111111111111111111111111111111111111111111111111",
                "State", "running",
                "Status", "Up 2 hours",
                "Labels", Map.of(
                        "org.opencontainers.image.revision", "deadbeef",
                        "SECRET_TOKEN", "should-be-filtered"))));
        when(client.inspectContainer(conn, "1.47", "abc123456789")).thenReturn(Map.of(
                "Id", "abc123456789",
                "Name", "/nexus-api",
                "Image", "sha256:1111111111111111111111111111111111111111111111111111111111111111",
                "RestartCount", 2,
                "State", Map.of("Status", "running", "StartedAt", "2026-12-29T10:00:00Z"),
                "HostConfig", Map.of("CpuQuota", 100000, "CpuPeriod", 100000, "Memory", 536870912L),
                "Config", Map.of(
                        "Image", "ghcr.io/neuroforge/api:1.0",
                        "Env", List.of("DB_PASS=secret"),
                        "Labels", Map.of("com.neuroforge.service", "backend", "AWS_SECRET", "hidden"))));

        DockerEngineReader reader = factory.openReader(conn);
        var ver = reader.version();
        assertEquals("27.3.1", ver.version());
        assertEquals("1.47", reader.capabilities().negotiatedApiVersion());

        List<ContainerSnapshot> snapshots = reader.containers(new ContainerQuery(true, 100));
        assertEquals(1, snapshots.size());
        assertEquals("nexus-api", snapshots.get(0).name());
        assertEquals(Map.of("org.opencontainers.image.revision", "deadbeef"), snapshots.get(0).allowlistedLabels());

        ContainerInspection inspection = reader.inspectContainer(new ContainerIdentity("abc123456789"));
        assertNotNull(inspection);
        assertEquals(2, inspection.restartCount());
        assertEquals(536870912L, inspection.memoryLimitBytes());
        assertEquals(Map.of("com.neuroforge.service", "backend"), inspection.allowlistedLabels());
    }
}
