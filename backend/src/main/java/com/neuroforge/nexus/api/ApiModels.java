package com.neuroforge.nexus.api;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

public final class ApiModels {
    private ApiModels() {
    }

    public record ApiResponse<T>(boolean success, String message, T data, String timestamp, String requestId) {
    }

    public record UserDto(
            String userId,
            String keycloakSubject,
            String name,
            String email,
            AppRole role,
            EmploymentStatus employmentStatus,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
    }

    public record SessionDto(
            String userId,
            String keycloakSubject,
            String name,
            String email,
            List<AppRole> roles,
            AppRole activeRole,
            boolean selectedRoleMatch,
            EmploymentStatus employmentStatus) {
    }

    public record AdminRegistrationRequest() {
    }

    public record ProvisionEmployeeRequest(
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Email @Size(max = 255) String email,
            @NotNull AppRole role) {
    }

    public record ChangeEmploymentStatusRequest(@NotNull EmploymentStatus employmentStatus) {
    }

    public record CreateProjectRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 10000) String description) {
    }

    public record UpdateProjectRequest(String name, String description, String status) {
    }

    public record ProjectDto(
            Long id,
            String name,
            String description,
            String status,
            String ownerId,
            String ownerName,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
    }

    public record AssignMemberRequest(@NotBlank @Size(max = 50) String userId) {
    }

    public record ProjectMemberDto(
            String userId,
            String name,
            String email,
            AppRole role,
            LocalDateTime assignedAt,
            LocalDateTime endedAt,
            String assignmentStatus) {
    }
}
