package com.neuroforge.nexus.api;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.api.Milestone2Models.CreateSprintRequest;
import com.neuroforge.nexus.api.Milestone2Models.SprintDto;
import com.neuroforge.nexus.api.Milestone2Models.UpdateSprintRequest;
import com.neuroforge.nexus.domain.SprintStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import com.neuroforge.nexus.service.SprintService;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class SprintController {
    private final SprintService sprints;
    private final AccessService access;

    public SprintController(SprintService sprints, AccessService access) {
        this.sprints = sprints;
        this.access = access;
    }

    @PostMapping("/projects/{projectId}/sprints")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@accessService.hasAnyRole(authentication, 'ADMIN', 'PROJECT_MANAGER')")
    public ApiResponse<SprintDto> createSprint(
            Authentication authentication,
            @PathVariable Long projectId,
            @Valid @RequestBody CreateSprintRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Sprint created", sprints.create(actor, projectId, request));
    }

    @GetMapping("/projects/{projectId}/sprints")
    public ApiResponse<List<SprintDto>> listProjectSprints(
            Authentication authentication,
            @PathVariable Long projectId,
            @RequestParam(required = false) SprintStatus status) {
        UserAccount actor = activeUser(authentication);
        return response("Project sprints", sprints.listByProject(actor, projectId, status));
    }

    @GetMapping("/sprints/active")
    public ApiResponse<List<SprintDto>> listActiveSprints(Authentication authentication) {
        UserAccount actor = activeUser(authentication);
        return response("Active sprints", sprints.listAccessibleByStatus(actor, SprintStatus.ACTIVE));
    }

    @GetMapping("/sprints/completed")
    public ApiResponse<List<SprintDto>> listCompletedSprints(Authentication authentication) {
        UserAccount actor = activeUser(authentication);
        return response("Completed sprints", sprints.listAccessibleByStatus(actor, SprintStatus.COMPLETED));
    }

    @GetMapping("/sprints/{sprintId}")
    public ApiResponse<SprintDto> getSprint(Authentication authentication, @PathVariable Long sprintId) {
        UserAccount actor = activeUser(authentication);
        return response("Sprint details", sprints.getById(actor, sprintId));
    }

    @PatchMapping("/sprints/{sprintId}")
    @PreAuthorize("@accessService.hasAnyRole(authentication, 'ADMIN', 'PROJECT_MANAGER')")
    public ApiResponse<SprintDto> updateSprint(
            Authentication authentication,
            @PathVariable Long sprintId,
            @Valid @RequestBody UpdateSprintRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Sprint updated", sprints.update(actor, sprintId, request));
    }

    private UserAccount activeUser(Authentication authentication) {
        return access.currentUser(authentication)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No active employee account is associated with this Keycloak identity"));
    }

    private static <T> ApiResponse<T> response(String message, T data) {
        return new ApiResponse<>(true, message, data, Instant.now().toString(), UUID.randomUUID().toString());
    }
}
