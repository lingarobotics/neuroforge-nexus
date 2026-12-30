package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/containers/registries")
@PreAuthorize("@accessService.hasRole(authentication, 'ADMIN')")
public class RegistryController {
    private final RegistryInventoryService service;
    private final AccessService access;

    RegistryController(RegistryInventoryService service, AccessService access) {
        this.service = service;
        this.access = access;
    }

    record Registration(@NotBlank @Size(max=150) String name, @NotNull RegistryProvider kind,
                        @NotBlank @Size(max=500) String endpoint, @Size(max=100) String namespace,
                        @NotNull @Pattern(regexp="ANONYMOUS|BASIC|BEARER") String method,
                        @Size(max=255) @Pattern(regexp="[^:\\p{Cntrl}]*") String username,
                        @Size(max=16384) String secret, boolean privateHost) {
        @Override public String toString() { return "Registry registration [redacted]"; }
    }
    record Request(@NotNull RegistryInventoryService.Operation operation, Long repositoryId, Long localId,
                   @Pattern(regexp="sha256:[0-9a-f]{64}") String digest) {}
    record PathInput(@NotBlank @Size(max=255) String path) {}
    record Namespace(@Size(max=100) String namespace) {}

    @GetMapping
    public ApiResponse<?> list(Authentication auth) {
        return ok(service.list(actor(auth)));
    }

    @PostMapping
    public ApiResponse<?> register(Authentication auth, @Valid @RequestBody Registration request) {
        return ok(service.register(actor(auth), request));
    }

    @PatchMapping("/{id}")
    public ApiResponse<?> configure(Authentication auth, @PathVariable Long id, @Valid @RequestBody Namespace request) {
        return ok(service.configure(actor(auth), id, request.namespace()));
    }

    @PostMapping("/{id}/repositories")
    public ApiResponse<?> add(Authentication auth, @PathVariable Long id, @Valid @RequestBody PathInput request) {
        return ok(service.add(actor(auth), id, request.path()));
    }

    @PostMapping("/{id}/runs")
    public ApiResponse<?> collect(Authentication auth, @PathVariable Long id, @Valid @RequestBody Request request) {
        return ok(service.collect(actor(auth), id, request));
    }

    @GetMapping("/{id}/inventory")
    public ApiResponse<?> inventory(Authentication auth, @PathVariable Long id, @RequestParam RegistryInventoryService.Section section,
            @RequestParam(required=false) Long repositoryId, @RequestParam(defaultValue="0") int page) {
        return ok(service.page(actor(auth), id, repositoryId, section, page));
    }

    @ExceptionHandler(RegistryFailure.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<?> invalid(RegistryFailure failure) {
        return new ApiResponse<>(false, failure.category, null, Instant.now().toString(), UUID.randomUUID().toString());
    }

    private UserAccount actor(Authentication auth) {
        return access.currentUser(auth).orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    private static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, "Registry", data, Instant.now().toString(), UUID.randomUUID().toString());
    }
}
