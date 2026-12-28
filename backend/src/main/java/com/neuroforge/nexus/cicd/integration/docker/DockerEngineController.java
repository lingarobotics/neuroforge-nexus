package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.ConnectionType;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/containers")
public class DockerEngineController {
    private final DockerEngineService service;
    private final AccessService access;

    public DockerEngineController(DockerEngineService service, AccessService access) {
        this.service = service;
        this.access = access;
    }

    @GetMapping("/engines")
    public ApiResponse<List<DockerEngineDto>> listEngines() {
        return response("Docker Engine connections",
                service.listConnections().stream().map(DockerEngineDto::from).toList());
    }

    @PostMapping("/engines")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<DockerEngineDto> registerEngine(
            Authentication authentication,
            @Valid @RequestBody RegisterDockerEngineRequest request) {
        UserAccount actor = activeUser(authentication);
        DockerEngineConnection conn = service.register(
                actor,
                request.name(),
                request.endpointUrl(),
                request.connectionType(),
                request.tlsEnabled(),
                request.caCert(),
                request.clientCert(),
                request.clientKey(),
                request.privateHost());
        return response("Docker Engine registered", DockerEngineDto.from(conn));
    }

    @PostMapping("/engines/test")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<Map<String, Object>> testEngine(
            Authentication authentication,
            @Valid @RequestBody TestDockerEngineRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Docker Engine test completed",
                service.testPreSave(
                        actor,
                        request.endpointUrl(),
                        request.privateHost(),
                        request.connectionType(),
                        request.tlsEnabled(),
                        request.caCert(),
                        request.clientCert(),
                        request.clientKey()));
    }

    @PostMapping("/engines/{engineId}/health-check")
    public ApiResponse<DockerEngineDto> checkHealth(
            Authentication authentication,
            @PathVariable Long engineId) {
        UserAccount actor = activeUser(authentication);
        return response("Docker Engine health checked",
                DockerEngineDto.from(service.checkHealth(actor, engineId)));
    }

    @PostMapping("/engines/{engineId}/revoke")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<DockerEngineDto> revokeEngine(
            Authentication authentication,
            @PathVariable Long engineId) {
        UserAccount actor = activeUser(authentication);
        return response("Docker Engine revoked",
                DockerEngineDto.from(service.revoke(actor, engineId)));
    }

    @GetMapping("/engines/{engineId}/containers")
    public ApiResponse<List<Map<String, Object>>> listContainers(
            @PathVariable Long engineId,
            @RequestParam(defaultValue = "true") boolean all) {
        return response("Docker containers", service.listContainers(engineId, all));
    }

    @GetMapping("/engines/{engineId}/containers/{containerId}")
    public ApiResponse<Map<String, Object>> inspectContainer(
            @PathVariable Long engineId,
            @PathVariable String containerId) {
        return response("Docker container details", service.inspectContainer(engineId, containerId));
    }

    @PostMapping("/engines/{engineId}/containers/{containerId}/start")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<Void> startContainer(
            Authentication authentication,
            @PathVariable Long engineId,
            @PathVariable String containerId) {
        UserAccount actor = activeUser(authentication);
        service.startContainer(actor, engineId, containerId);
        return response("Container started", null);
    }

    @PostMapping("/engines/{engineId}/containers/{containerId}/stop")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<Void> stopContainer(
            Authentication authentication,
            @PathVariable Long engineId,
            @PathVariable String containerId) {
        UserAccount actor = activeUser(authentication);
        service.stopContainer(actor, engineId, containerId);
        return response("Container stopped", null);
    }

    @GetMapping("/engines/{engineId}/containers/{containerId}/logs")
    public ApiResponse<Map<String, Object>> getContainerLogs(
            @PathVariable Long engineId,
            @PathVariable String containerId,
            @RequestParam(defaultValue = "200") int tail) {
        String logs = service.getContainerLogs(engineId, containerId, tail);
        return response("Container logs", Map.of("containerId", containerId, "logs", logs));
    }

    @GetMapping("/engines/{engineId}/images")
    public ApiResponse<List<Map<String, Object>>> listImages(@PathVariable Long engineId) {
        return response("Docker Engine images", service.listImages(engineId));
    }

    @PostMapping("/engines/{engineId}/images/pull")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<Void> pullImage(
            Authentication authentication,
            @PathVariable Long engineId,
            @RequestParam @NotBlank String fromImage,
            @RequestParam(defaultValue = "latest") String tag) {
        UserAccount actor = activeUser(authentication);
        service.pullImage(actor, engineId, fromImage, tag);
        return response("Image pulled", null);
    }

    private UserAccount activeUser(Authentication authentication) {
        return access.currentUser(authentication)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No active employee account is associated with this Keycloak identity"));
    }

    private static <T> ApiResponse<T> response(String message, T data) {
        return new ApiResponse<>(true, message, data, Instant.now().toString(), UUID.randomUUID().toString());
    }

    public record RegisterDockerEngineRequest(
            @NotBlank String name,
            @NotBlank String endpointUrl,
            ConnectionType connectionType,
            boolean tlsEnabled,
            String caCert,
            String clientCert,
            String clientKey,
            boolean privateHost) {
        @Override
        public String toString() {
            return "RegisterDockerEngineRequest[name=" + name + ", endpointUrl=" + endpointUrl + ", certs=[REDACTED]]";
        }
    }

    public record TestDockerEngineRequest(
            @NotBlank String endpointUrl,
            boolean privateHost,
            ConnectionType connectionType,
            boolean tlsEnabled,
            String caCert,
            String clientCert,
            String clientKey) {
        @Override
        public String toString() {
            return "TestDockerEngineRequest[endpointUrl=" + endpointUrl + ", tlsEnabled=" + tlsEnabled + ", certs=[REDACTED]]";
        }
    }

    public record DockerEngineDto(
            Long id,
            String name,
            String endpointUrl,
            String connectionType,
            boolean tlsEnabled,
            boolean privateHost,
            boolean hostApproved,
            String status,
            String lastHealthStatus,
            String lastHealthMessage,
            LocalDateTime lastHealthCheckedAt,
            String engineVersion) {
        public static DockerEngineDto from(DockerEngineConnection c) {
            return new DockerEngineDto(
                    c.id,
                    c.name,
                    c.endpointUrl,
                    c.connectionType.name(),
                    c.tlsEnabled,
                    c.privateHost,
                    c.hostApproved,
                    c.status.name(),
                    c.lastHealthStatus.name(),
                    c.lastHealthMessage,
                    c.lastHealthCheckedAt,
                    c.engineVersion);
        }
    }
}
