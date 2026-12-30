package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.ConnectionType;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.EndpointKind;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.EnvironmentClass;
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
@PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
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
                request.privateHost(),
                request.environmentClass(),
                request.endpointKind());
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

    @PostMapping("/engines/{engineId}/approve")
    public ApiResponse<DockerEngineDto> approve(Authentication authentication, @PathVariable Long engineId) {
        return response("Docker Engine approved", DockerEngineDto.from(service.approve(activeUser(authentication), engineId)));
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
    public ApiResponse<List<DockerEngineService.ContainerSummary>> listContainers(
            @PathVariable Long engineId,
            @RequestParam(defaultValue = "true") boolean all) {
        return response("Docker containers", service.listContainers(engineId, all));
    }

    @GetMapping("/engines/{engineId}/images")
    public ApiResponse<List<DockerEngineService.ImageSummary>> listImages(@PathVariable Long engineId) {
        return response("Docker Engine images", service.listImages(engineId));
    }

    @GetMapping({"/engines/{engineId}/containers/{containerId}", "/engines/{engineId}/containers/{containerId}/logs"})
    public void restrictedInspection() {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only summary inventory is supported");
    }

    @PostMapping({"/engines/{engineId}/containers/{containerId}/start",
            "/engines/{engineId}/containers/{containerId}/stop", "/engines/{engineId}/images/pull"})
    public void restrictedOperation() {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Docker Engine access is read-only");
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
            @NotBlank @jakarta.validation.constraints.Size(max = 150) String name,
            @NotBlank @jakarta.validation.constraints.Size(max = 500) String endpointUrl,
            ConnectionType connectionType,
            boolean tlsEnabled,
            @jakarta.validation.constraints.Size(max = 65536) String caCert,
            @jakarta.validation.constraints.Size(max = 65536) String clientCert,
            @jakarta.validation.constraints.Size(max = 65536) String clientKey,
            boolean privateHost,
            EnvironmentClass environmentClass,
            EndpointKind endpointKind) {
        @Override
        public String toString() {
            return "RegisterDockerEngineRequest[name=" + name + ", endpointUrl=" + endpointUrl + ", certs=[REDACTED]]";
        }
    }

    public record TestDockerEngineRequest(
            @NotBlank @jakarta.validation.constraints.Size(max = 500) String endpointUrl,
            boolean privateHost,
            ConnectionType connectionType,
            boolean tlsEnabled,
            @jakarta.validation.constraints.Size(max = 65536) String caCert,
            @jakarta.validation.constraints.Size(max = 65536) String clientCert,
            @jakarta.validation.constraints.Size(max = 65536) String clientKey) {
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
            String engineVersion,
            String environmentClass,
            String endpointKind,
            boolean monitoringEnabled,
            String monitoringStatus,
            String negotiatedApiVersion,
            Instant certificateExpiresAt) {
        public static DockerEngineDto from(DockerEngineConnection c) {
            return new DockerEngineDto(
                    c.id,
                    c.name,
                    c.endpointUrl,
                    c.connectionType.name(),
                    c.tlsEnabled,
                    c.privateHost,
                    c.hostApproved && c.approvedDestination != null,
                    c.status == com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus.ACTIVE
                            && c.approvedDestination == null ? "PENDING_APPROVAL" : c.status.name(),
                    c.lastHealthStatus.name(),
                    c.lastHealthMessage,
                    c.lastHealthCheckedAt,
                    c.engineVersion,
                    c.environmentClass != null ? c.environmentClass.name() : "OTHER",
                    c.endpointKind != null ? c.endpointKind.name() : "REMOTE_ENGINE",
                    c.monitoringEnabled,
                    c.monitoringStatus != null ? c.monitoringStatus.name() : "DISABLED",
                    c.negotiatedApiVersion,
                    c.certificateExpiresAt);
        }
    }
}
