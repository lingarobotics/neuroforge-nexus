package com.neuroforge.nexus.api;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.api.ApiModels.ResignationRequestDto;
import com.neuroforge.nexus.api.ApiModels.ResignationRequestSubmission;
import com.neuroforge.nexus.api.ApiModels.ResignationRequestRejection;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import com.neuroforge.nexus.service.ResignationService;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class ResignationController {
    private final ResignationService resignations;
    private final AccessService access;

    public ResignationController(ResignationService resignations, AccessService access) {
        this.resignations = resignations;
        this.access = access;
    }

    @PostMapping("/employees/me/resignation-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ResignationRequestDto> submit(
            Authentication authentication,
            @Valid @RequestBody ResignationRequestSubmission request) {
        return response("Resignation request submitted",
                resignations.submit(activeUser(authentication), request.reason()));
    }

    @GetMapping("/employees/me/resignation-requests")
    public ApiResponse<List<ResignationRequestDto>> myRequests(Authentication authentication) {
        return response("Resignation requests", resignations.forEmployee(activeUser(authentication)));
    }

    @GetMapping("/employees/resignation-requests/pending")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<List<ResignationRequestDto>> pending() {
        return response("Pending resignation requests", resignations.pending());
    }

    @PostMapping("/employees/{userId}/resignation-requests/{requestId}/approve")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<ResignationRequestDto> approve(
            Authentication authentication,
            @PathVariable String userId,
            @PathVariable Long requestId) {
        return response("Resignation request approved",
                resignations.approve(activeUser(authentication), userId, requestId));
    }

    @PostMapping("/employees/{userId}/resignation-requests/{requestId}/reject")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    public ApiResponse<ResignationRequestDto> reject(
            Authentication authentication,
            @PathVariable String userId,
            @PathVariable Long requestId,
            @Valid @RequestBody ResignationRequestRejection request) {
        return response("Resignation request denied",
                resignations.reject(activeUser(authentication), userId, requestId, request.reason()));
    }

    private UserAccount activeUser(Authentication authentication) {
        return access.currentUser(authentication)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated employee not found"));
    }

    private static <T> ApiResponse<T> response(String message, T data) {
        return new ApiResponse<>(true, message, data, Instant.now().toString(), UUID.randomUUID().toString());
    }
}
