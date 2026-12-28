package com.neuroforge.nexus.cicd.api;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.cicd.domain.CodeAnalysisRun;
import com.neuroforge.nexus.cicd.integration.sonarqube.CodeAnalysisService;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.security.AccessService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/code-analysis")
public class CodeAnalysisController {
    private final CodeAnalysisService codeAnalysis;
    private final AccessService access;

    public CodeAnalysisController(CodeAnalysisService codeAnalysis, AccessService access) {
        this.codeAnalysis = codeAnalysis;
        this.access = access;
    }

    @GetMapping("/projects/{projectId}/runs")
    public ApiResponse<List<CodeAnalysisRunDto>> listRuns(
            Authentication authentication,
            @PathVariable Long projectId) {
        UserAccount actor = activeUser(authentication);
        List<CodeAnalysisRunDto> list = codeAnalysis.listRunsByProject(actor, projectId)
                .stream().map(CodeAnalysisRunDto::from).toList();
        return response("Code analysis runs", list);
    }

    @PostMapping("/projects/{projectId}/runs")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CodeAnalysisRunDto> startRun(
            Authentication authentication,
            @PathVariable Long projectId,
            @Valid @RequestBody StartCodeAnalysisRequest request) {
        UserAccount actor = activeUser(authentication);
        CodeAnalysisRun run = codeAnalysis.startRun(
                actor,
                projectId,
                request.associationId(),
                request.repositoryIntegrationId(),
                request.branch(),
                request.commitSha(),
                request.analysisConfig());
        return response("Code analysis run initiated", CodeAnalysisRunDto.from(run));
    }

    @GetMapping("/projects/{projectId}/associations/{associationId}/measures")
    public ApiResponse<Map<String, Object>> getMeasures(
            Authentication authentication,
            @PathVariable Long projectId,
            @PathVariable Long associationId) {
        UserAccount actor = activeUser(authentication);
        return response("SonarQube component measures",
                codeAnalysis.getProjectMeasures(actor, projectId, associationId));
    }

    private UserAccount activeUser(Authentication authentication) {
        return access.currentUser(authentication)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No active employee account is associated with this Keycloak identity"));
    }

    private static <T> ApiResponse<T> response(String message, T data) {
        return new ApiResponse<>(true, message, data, Instant.now().toString(), UUID.randomUUID().toString());
    }

    public record StartCodeAnalysisRequest(
            @NotNull Long associationId,
            @NotNull Long repositoryIntegrationId,
            @NotBlank String branch,
            String commitSha,
            Map<String, Object> analysisConfig) {
    }

    public record CodeAnalysisRunDto(
            Long id,
            Long projectId,
            Long associationId,
            String sonarProjectKey,
            Long repositoryIntegrationId,
            String branch,
            String commitSha,
            String status,
            String runnerJobId,
            String ceTaskId,
            String analysisId,
            String failureCategory,
            String failureMessage,
            LocalDateTime startedAt,
            LocalDateTime completedAt) {
        public static CodeAnalysisRunDto from(CodeAnalysisRun r) {
            return new CodeAnalysisRunDto(
                    r.id,
                    r.project.id,
                    r.association.id,
                    r.association.sonarProjectKey,
                    r.repositoryIntegration.id,
                    r.branch,
                    r.commitSha,
                    r.status.name(),
                    r.runnerJobId,
                    r.ceTaskId,
                    r.analysisId,
                    r.failureCategory,
                    r.failureMessage,
                    r.startedAt,
                    r.completedAt);
        }
    }
}
