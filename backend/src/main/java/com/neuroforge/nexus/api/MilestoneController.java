package com.neuroforge.nexus.api;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.api.ApiModels.AssignMemberRequest;
import com.neuroforge.nexus.api.ApiModels.ChangeEmploymentStatusRequest;
import com.neuroforge.nexus.api.ApiModels.CreateProjectRequest;
import com.neuroforge.nexus.api.ApiModels.ProjectDto;
import com.neuroforge.nexus.api.ApiModels.ProjectMemberDto;
import com.neuroforge.nexus.api.ApiModels.ProvisionEmployeeRequest;
import com.neuroforge.nexus.api.ApiModels.SessionDto;
import com.neuroforge.nexus.api.ApiModels.UpdateProjectRequest;
import com.neuroforge.nexus.api.ApiModels.UserDto;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import com.neuroforge.nexus.service.EmployeeService;
import com.neuroforge.nexus.service.IdentityService;
import com.neuroforge.nexus.service.ProjectService;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class MilestoneController {
    private final IdentityService identity;
    private final EmployeeService employees;
    private final ProjectService projects;
    private final AccessService access;

    public MilestoneController(
            IdentityService identity, EmployeeService employees, ProjectService projects, AccessService access) {
        this.identity = identity;
        this.employees = employees;
        this.projects = projects;
        this.access = access;
    }

    @PostMapping("/auth/admin-registration")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<SessionDto> registerInitialAdmin(@AuthenticationPrincipal Jwt token) {
        return response("Initial administrator registered", identity.registerInitialAdmin(token));
    }

    @GetMapping("/auth/me")
    public ApiResponse<SessionDto> currentSession(
            @AuthenticationPrincipal Jwt token,
            @RequestParam(required = false) AppRole requestedRole) {
        return response("Authenticated user profile", identity.currentSession(token, requestedRole));
    }

    @GetMapping("/employees")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<List<UserDto>> listEmployees() {
        return response("Employees", employees.listEmployees());
    }

    @PostMapping("/employees")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<UserDto> provisionEmployee(
            Authentication authentication,
            @Valid @RequestBody ProvisionEmployeeRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Employee provisioned", employees.provision(actor, request));
    }

    @PatchMapping("/employees/{userId}/employment-status")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<UserDto> changeEmploymentStatus(
            Authentication authentication,
            @PathVariable String userId,
            @Valid @RequestBody ChangeEmploymentStatusRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Employment status updated",
                employees.changeEmploymentStatus(actor, userId, request.employmentStatus()));
    }

    @PostMapping("/employees/{userId}/retry-deactivation")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<Void> retryDeactivation(Authentication authentication, @PathVariable String userId) {
        UserAccount actor = activeUser(authentication);
        employees.retryDeactivation(actor, userId);
        return response("Keycloak deactivation retry scheduled", null);
    }

    @GetMapping("/projects")
    public ApiResponse<List<ProjectDto>> listProjects(Authentication authentication) {
        UserAccount actor = activeUser(authentication);
        return response("Projects", projects.list(actor));
    }

    @PostMapping("/projects")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@accessService.hasAnyRole(authentication, 'ADMIN', 'PROJECT_MANAGER')")
    public ApiResponse<ProjectDto> createProject(
            Authentication authentication,
            @Valid @RequestBody CreateProjectRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Project created", projects.create(actor, request));
    }

    @PatchMapping("/projects/{projectId}")
    @PreAuthorize("@accessService.hasAnyRole(authentication, 'ADMIN', 'PROJECT_MANAGER')")
    public ApiResponse<ProjectDto> updateProject(
            Authentication authentication,
            @PathVariable Long projectId,
            @RequestBody UpdateProjectRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Project updated", projects.update(actor, projectId, request));
    }

    @GetMapping("/projects/{projectId}/members")
    public ApiResponse<List<ProjectMemberDto>> listProjectMembers(
            Authentication authentication, @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        return response("Project members", projects.members(actor, projectId));
    }

    @PostMapping("/projects/{projectId}/members")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@accessService.hasAnyRole(authentication, 'ADMIN', 'PROJECT_MANAGER')")
    public ApiResponse<ProjectMemberDto> assignMember(
            Authentication authentication,
            @PathVariable Long projectId,
            @Valid @RequestBody AssignMemberRequest request) {
        UserAccount actor = activeUser(authentication);
        return response("Project member assigned", projects.assign(actor, projectId, request));
    }

    @DeleteMapping("/projects/{projectId}/members/{userId}")
    @PreAuthorize("@accessService.hasAnyRole(authentication, 'ADMIN', 'PROJECT_MANAGER')")
    public ApiResponse<Void> endMembership(
            Authentication authentication, @PathVariable Long projectId, @PathVariable String userId) {
        UserAccount actor = activeUser(authentication);
        projects.endMembership(actor, projectId, userId);
        return response("Project membership ended", null);
    }

    private static <T> ApiResponse<T> response(String message, T data) {
        return new ApiResponse<>(true, message, data, Instant.now().toString(), UUID.randomUUID().toString());
    }

    private UserAccount activeUser(Authentication authentication) {
        return access.currentUser(authentication)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No active employee account is associated with this Keycloak identity"));
    }
}
