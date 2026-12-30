package com.neuroforge.nexus.cicd.integration.docker;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.repository.DockerEngineConnectionRepository;
import com.neuroforge.nexus.cicd.security.*;
import com.neuroforge.nexus.domain.*;
import java.net.URI;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class DockerEngineApprovalTest {
    private final OutboundConnectionGuard guard = new OutboundConnectionGuard(new CicdProperties());

    @Test void approvalRequiresActiveAdminAndRevalidationBeforeInventory() {
        var repo = mock(DockerEngineConnectionRepository.class);
        var client = mock(DockerEngineClient.class);
        var audit = mock(CicdAuditService.class);
        var service = new DockerEngineService(repo, client, null, guard, new CicdAccessService(null, null), audit);
        var actor = new UserAccount();
        actor.role = AppRole.DEVELOPER;
        var conn = new DockerEngineConnection();
        conn.id = 4L;
        conn.privateHost = true;
        conn.endpointUrl = "https://127.0.0.1:2376";
        when(repo.lockById(conn.id)).thenReturn(Optional.of(conn));
        when(repo.save(conn)).thenReturn(conn);
        assertThrows(ResponseStatusException.class, () -> service.approve(actor, 4L));
        actor.role = AppRole.ADMIN;
        actor.employmentStatus = null;
        assertThrows(ResponseStatusException.class, () -> service.approve(actor, 4L));
        actor.employmentStatus = EmploymentStatus.ACTIVE;
        assertThrows(ResponseStatusException.class, () -> service.listImages(4L));
        verifyNoInteractions(client, audit);
        service.approve(actor, 4L);
        verify(client).validateStored(conn);
        verify(audit).record("DOCKER_ENGINE_APPROVED", actor, "DOCKER_ENGINE", "4", Map.of("privateHost", true));
        assertEquals(ConnectionStatus.ACTIVE, conn.status);
        assertSame(actor, conn.hostApprovedBy);
        assertNotNull(conn.hostApprovedAt);
        assertTrue(conn.hostApproved);
        assertThrows(ResponseStatusException.class, () -> service.approve(actor, 4L));
        assertThrows(ResponseStatusException.class, () -> guard.pinnedClient(URI.create(conn.endpointUrl),
                true, null, conn.endpointUrl + "|[127.0.0.2]"));
        service.revoke(actor, 4L);
        assertNull(conn.approvedDestination);
        assertThrows(ResponseStatusException.class, () -> service.listContainers(4L, true));
        assertThrows(ResponseStatusException.class, () -> service.approve(actor, 4L));
        verify(client, never()).getVersion(any());
    }

    @Test void prohibitMetadataEvenWithApprovalAndBlockUnsafeOperations() {
        for (var host : new String[]{"169.254.169.254", "168.63.129.16", "0.0.0.0", "[fe80::1]"}) {
            assertThrows(ResponseStatusException.class, () -> guard.buildSecureRestClient("https://" + host, true));
        }
        var controller = new DockerEngineController(null, null);
        assertEquals(403, assertThrows(ResponseStatusException.class, controller::restrictedInspection).getStatusCode().value());
        assertEquals(403, assertThrows(ResponseStatusException.class, controller::restrictedOperation).getStatusCode().value());
        var image = DockerEngineService.image(Map.of("Id", "public", "Labels", "sensitive", "Config", "sensitive"));
        assertFalse(image.toString().contains("sensitive"));
        assertEquals("29.0", DockerEngineClient.compatibleVersion(
                Map.of("Version", "29.0", "ApiVersion", "1.57", "MinAPIVersion", "1.44")));
        assertEquals("1.47", DockerEngineClient.negotiateApiVersion("1.57", "1.44"));
        assertThrows(ResponseStatusException.class,
                () -> DockerEngineClient.compatibleVersion(
                        Map.of("Version", "29.0", "ApiVersion", "1.58", "MinAPIVersion", "1.48")));
    }
}
