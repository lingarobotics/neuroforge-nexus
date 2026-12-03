package com.neuroforge.nexus.api;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.email.EmailDeliveryStatus;
import com.neuroforge.nexus.email.EmailType;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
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
            CredentialStatus credentialStatus,
            LocalDateTime noticePeriodStartedAt,
            LocalDate noticeStartDate,
            LocalDate expectedLastWorkingDate,
            String noticePeriodReason,
            LocalDateTime terminatedAt,
            LocalDate terminationEffectiveDate,
            String terminationReason,
            String keycloakDeactivationStatus,
            EmailDeliveryStatus lastEmailDeliveryStatus,
            String lastEmailFailureReason,
            LocalDateTime lastEmailAttemptAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
    }

    public record EmployeeSummaryDto(
            String userId,
            String name,
            String email,
            AppRole role,
            EmploymentStatus employmentStatus) {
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

    public record ForgotPasswordRequest(
            @NotBlank @Email @Size(max = 255) String email) {
    }

    public record ProvisionEmployeeRequest(
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Email @Size(max = 255) String email,
            @NotNull AppRole role,
            @AssertTrue(message = "Employee email ownership must be verified before provisioning")
            boolean emailOwnershipVerified) {
    }

    public record ChangeEmploymentStatusRequest(
            @NotNull EmploymentStatus employmentStatus,
            @Size(max = 1000) String reason,
            LocalDate effectiveDate) {
    }

    public record NoticePeriodRequest(
            @NotBlank @Size(max = 1000) String reason) {
    }

    public record ResignationRequestSubmission(
            @NotBlank @Size(max = 1000) String reason) {
    }

    public record ResignationRequestRejection(
            @NotBlank @Size(max = 2000) String reason) {
    }

    public record AdminTransferRequestSubmission(
            @NotBlank @Email @Size(max = 255) String email) {
    }

    public record AdminTransferRequestDto(String recipientEmail, String status, LocalDateTime expiresAt) {
    }

    public record AdminTransferRegistrationRequest(
            @NotBlank @Size(min = 40, max = 128) String token,
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Email @Size(max = 255) String email) {
        @Override
        public String toString() {
            return "AdminTransferRegistrationRequest[name=" + name + ", email=" + email + ", token=[REDACTED]]";
        }
    }

    public record AdminTransferCompletionRequest(
            @NotBlank @Size(min = 40, max = 128) String token) {
        @Override
        public String toString() {
            return "AdminTransferCompletionRequest[token=[REDACTED]]";
        }
    }

    public record ResignationRequestDto(
            Long id,
            String employeeUserId,
            String employeeName,
            String reason,
            String status,
            LocalDateTime requestedAt,
            String reviewerUserId,
            LocalDateTime reviewedAt) {
    }

    public record TerminateEmployeeRequest(
            @NotBlank @Size(max = 1000) String reason,
            LocalDate effectiveDate) {
    }

    public record ChangeRoleRequest(
            @NotNull AppRole role,
            @NotBlank @Size(max = 1000) String reason) {
    }

    public record EmailDeliveryDto(
            Long id,
            EmailType emailType,
            EmailDeliveryStatus deliveryStatus,
            int attempts,
            LocalDateTime lastAttemptAt,
            LocalDateTime sentAt,
            String providerMessageId,
            String failureReason) {
    }

    public record CredentialDeliveryResponse(
            UserDto employee,
            EmailDeliveryDto delivery) {
    }

    public record CreateProjectRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 10000) String description,
            @Size(max = 50) String ownerUserId) {
    }

    public record UpdateProjectRequest(
            @Size(max = 200) String name,
            @Size(max = 10000) String description,
            String status,
            @Size(max = 50) String ownerUserId) {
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
