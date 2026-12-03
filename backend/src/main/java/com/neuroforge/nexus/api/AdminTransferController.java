package com.neuroforge.nexus.api;

import com.neuroforge.nexus.api.ApiModels.AdminTransferCompletionRequest;
import com.neuroforge.nexus.api.ApiModels.AdminTransferRequestDto;
import com.neuroforge.nexus.api.ApiModels.AdminTransferRequestSubmission;
import com.neuroforge.nexus.api.ApiModels.AdminTransferRegistrationRequest;
import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.api.ApiModels.SessionDto;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import com.neuroforge.nexus.service.AdminTransferService;
import com.neuroforge.nexus.service.IdentityService;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class AdminTransferController {
    private final AdminTransferService transfers;
    private final AccessService access;
    private final IdentityService identity;

    public AdminTransferController(
            AdminTransferService transfers, AccessService access, IdentityService identity) {
        this.transfers = transfers;
        this.access = access;
        this.identity = identity;
    }

    @PostMapping("/auth/admin-transfer-registration")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<Void> registerRecipient(@Valid @RequestBody AdminTransferRegistrationRequest request) {
        transfers.registerRecipient(request);
        return response("Registration processed. Sign in with the invited email to complete the transfer.", null);
    }

    @PostMapping("/admin/transfers")
    @PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<AdminTransferRequestDto> requestTransfer(
            Authentication authentication,
            @Valid @RequestBody AdminTransferRequestSubmission request) {
        UserAccount admin = activeAdmin(authentication);
        return response("Administrator transfer invitation queued",
                transfers.requestTransfer(admin, request.email()));
    }

    @PostMapping("/admin/transfers/complete")
    public ApiResponse<SessionDto> completeTransfer(
            @Valid @RequestBody AdminTransferCompletionRequest request,
            @org.springframework.security.core.annotation.AuthenticationPrincipal Jwt token) {
        transfers.completeTransfer(request.token(), token);
        return response("Administrator access transferred", identity.currentSession(token, null));
    }

    private UserAccount activeAdmin(Authentication authentication) {
        return access.currentUser(authentication)
                .filter(user -> user.role == com.neuroforge.nexus.domain.AppRole.ADMIN)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "An active administrator is required"));
    }

    private static <T> ApiResponse<T> response(String message, T data) {
        return new ApiResponse<>(true, message, data, Instant.now().toString(), UUID.randomUUID().toString());
    }
}
