package com.neuroforge.nexus.service;

import com.neuroforge.nexus.api.ApiModels.NoticePeriodRequest;
import com.neuroforge.nexus.api.ApiModels.ResignationRequestDto;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.AuditLog;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.ResignationRequest;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.AuditLogRepository;
import com.neuroforge.nexus.repository.ResignationRequestRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.Hibernate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ResignationService {
    private final ResignationRequestRepository requests;
    private final UserRepository users;
    private final EmployeeService employees;
    private final AuditLogRepository auditLogs;
    private final Clock clock;

    public ResignationService(
            ResignationRequestRepository requests,
            UserRepository users,
            EmployeeService employees,
            AuditLogRepository auditLogs,
            Clock clock) {
        this.requests = requests;
        this.users = users;
        this.employees = employees;
        this.auditLogs = auditLogs;
        this.clock = clock;
    }

    @Transactional
    public ResignationRequestDto submit(UserAccount employee, String reason) {
        employee = users.findByUserIdForUpdate(employee.userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
        if (employee.employmentStatus != EmploymentStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only active employees may submit a resignation request");
        }
        if (employee.role == AppRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Administrators cannot request resignation while holding administrator access");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        requests.findFirstByEmployeeIdAndStatusOrderByReviewedAtDesc(employee.id, "REJECTED")
                .map(request -> request.cooldownUntil)
                .filter(cooldownUntil -> cooldownUntil != null && cooldownUntil.isAfter(now))
                .ifPresent(cooldownUntil -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "A resignation request cannot be submitted until " + cooldownUntil);
                });
        if (requests.existsByEmployeeIdAndStatus(employee.id, "PENDING")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A resignation request is already pending");
        }
        ResignationRequest request = new ResignationRequest();
        request.employee = employee;
        request.reason = reason.trim();
        request.status = "PENDING";
        request = requests.saveAndFlush(request);
        audit("RESIGNATION_REQUEST_SUBMITTED", employee, employee.userId,
                Map.of("requestId", request.id));
        return toDto(request);
    }

    @Transactional(readOnly = true)
    public List<ResignationRequestDto> pending() {
        return requests.findAllByStatusOrderByRequestedAtAsc("PENDING").stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ResignationRequestDto> forEmployee(UserAccount employee) {
        return requests.findAllByEmployeeIdOrderByRequestedAtDesc(employee.id).stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public ResignationRequestDto approve(UserAccount admin, String employeeUserId, Long requestId) {
        ResignationRequest request = requests.findByIdForUpdate(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Resignation request not found"));
        if (!request.employee.userId.equals(employeeUserId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resignation request not found");
        }
        if (!"PENDING".equals(request.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Resignation request is no longer pending");
        }
        employees.initiateNoticePeriod(admin, employeeUserId, new NoticePeriodRequest(request.reason));
        request.status = "APPROVED";
        request.reviewedBy = admin;
        request.reviewedAt = LocalDateTime.now(clock);
        request = requests.save(request);
        audit("RESIGNATION_REQUEST_APPROVED", admin, employeeUserId,
                Map.of("requestId", request.id, "noticeStartDate", LocalDateTime.now(clock).toLocalDate().toString()));
        return toDto(request);
    }

    @Transactional
    public ResignationRequestDto reject(
            UserAccount admin, String employeeUserId, Long requestId, String rejectionReason) {
        UserAccount employee = users.findByUserIdForUpdate(employeeUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Resignation request not found"));
        ResignationRequest request = requests.findByIdForUpdate(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Resignation request not found"));
        if (!request.employee.id.equals(employee.id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resignation request not found");
        }
        if (!"PENDING".equals(request.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Resignation request is no longer pending");
        }

        LocalDateTime reviewedAt = LocalDateTime.now(clock);
        request.status = "REJECTED";
        request.reviewedBy = admin;
        request.reviewedAt = reviewedAt;
        request.rejectionReason = rejectionReason.trim();
        request.cooldownUntil = reviewedAt.plus(Period.ofMonths(3));
        request = requests.save(request);
        audit("RESIGNATION_REQUEST_REJECTED", admin, employee.userId,
                Map.of("requestId", request.id,
                        "internalRejectionReason", request.rejectionReason,
                        "cooldownUntil", request.cooldownUntil.toString()));
        return toDto(request);
    }

    private ResignationRequestDto toDto(ResignationRequest request) {
        UserAccount employee = Hibernate.unproxy(request.employee, UserAccount.class);
        UserAccount reviewer = request.reviewedBy != null
                ? Hibernate.unproxy(request.reviewedBy, UserAccount.class)
                : null;
        return new ResignationRequestDto(
                request.id,
                employee.userId,
                employee.name,
                request.reason,
                request.status,
                request.requestedAt,
                reviewer != null ? reviewer.userId : null,
                request.reviewedAt);
    }

    private void audit(String action, UserAccount actor, String targetId, Map<String, Object> metadata) {
        AuditLog log = new AuditLog();
        log.actor = actor;
        log.action = action;
        log.targetType = "USER";
        log.targetId = targetId;
        log.correlationId = UUID.randomUUID().toString();
        log.metadata = new LinkedHashMap<>(metadata);
        auditLogs.save(log);
    }
}
