package com.neuroforge.nexus.api;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.api.Milestone2Models.SprintDashboardDto;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import com.neuroforge.nexus.service.SprintDashboardService;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class SprintDashboardController {
    private final SprintDashboardService dashboards;
    private final AccessService access;

    public SprintDashboardController(SprintDashboardService dashboards, AccessService access) {
        this.dashboards = dashboards;
        this.access = access;
    }

    @GetMapping("/sprints/{sprintId}/dashboard")
    public ApiResponse<SprintDashboardDto> getSprintDashboard(
            Authentication authentication,
            @PathVariable Long sprintId) {
        UserAccount actor = access.currentUser(authentication)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No active employee account is associated with this Keycloak identity"));
        return new ApiResponse<>(
                true,
                "Sprint dashboard",
                dashboards.getDashboard(actor, sprintId),
                Instant.now().toString(),
                UUID.randomUUID().toString());
    }
}
