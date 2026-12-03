package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.ResignationRequest;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.ResignationRequestRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class ResignationServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);

    private final ResignationRequestRepository requests = org.mockito.Mockito.mock(ResignationRequestRepository.class);
    private final UserRepository users = org.mockito.Mockito.mock(UserRepository.class);
    private final EmployeeService employees = org.mockito.Mockito.mock(EmployeeService.class);
    private final AuditLogRepository auditLogs = org.mockito.Mockito.mock(AuditLogRepository.class);
    private final ResignationService service = new ResignationService(
            requests, users, employees, auditLogs, CLOCK);

    @Test
    void denialStoresInternalReasonAndThreeMonthCooldownWithoutChangingEmployment() {
        UserAccount employee = employee(AppRole.DEVELOPER);
        UserAccount admin = employee(AppRole.ADMIN);
        ResignationRequest request = new ResignationRequest();
        request.id = 19L;
        request.employee = employee;
        request.reason = "Moving to another opportunity";
        request.status = "PENDING";
        when(users.findByUserIdForUpdate(employee.userId)).thenReturn(Optional.of(employee));
        when(requests.findByIdForUpdate(request.id)).thenReturn(Optional.of(request));
        when(requests.save(any(ResignationRequest.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.reject(admin, employee.userId, request.id, "Internal headcount review");

        assertEquals("REJECTED", request.status);
        assertEquals("Internal headcount review", request.rejectionReason);
        assertEquals(LocalDateTime.of(2027, 3, 2, 10, 0), request.cooldownUntil);
        assertEquals(EmploymentStatus.ACTIVE, employee.employmentStatus);
        assertEquals("Moving to another opportunity", result.reason());
        assertEquals("REJECTED", result.status());
        verify(employees, never()).initiateNoticePeriod(any(), any(), any());
        verify(requests).save(request);
    }

    @Test
    void rejectedRequestPreventsAnotherSubmissionUntilCooldownExpires() {
        UserAccount employee = employee(AppRole.DEVELOPER);
        ResignationRequest rejected = new ResignationRequest();
        rejected.status = "REJECTED";
        rejected.cooldownUntil = LocalDateTime.of(2027, 1, 1, 0, 0);
        when(users.findByUserIdForUpdate(employee.userId)).thenReturn(Optional.of(employee));
        when(requests.findFirstByEmployeeIdAndStatusOrderByReviewedAtDesc(employee.id, "REJECTED"))
                .thenReturn(Optional.of(rejected));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.submit(employee, "Another request"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(requests, never()).save(any(ResignationRequest.class));
    }

    @Test
    void administratorsCannotSubmitResignationRequests() {
        UserAccount admin = employee(AppRole.ADMIN);
        when(users.findByUserIdForUpdate(admin.userId)).thenReturn(Optional.of(admin));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.submit(admin, "Resignation"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(requests, never()).save(any(ResignationRequest.class));
    }

    private static UserAccount employee(AppRole role) {
        UserAccount user = new UserAccount();
        user.id = role == AppRole.ADMIN ? 2L : 1L;
        user.userId = role.name() + "-00001";
        user.role = role;
        user.employmentStatus = EmploymentStatus.ACTIVE;
        return user;
    }
}
