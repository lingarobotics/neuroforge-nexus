package com.neuroforge.nexus.cicd.integration.github;

import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import java.util.Map;

/** Validates GitHub REST and signed workflow_run data before any attempt is changed. */
public record GitHubWorkflowRun(long id, int number, BuildStatus status) {
    public static Long positiveId(Object value) {
        if (value instanceof Long || value instanceof Integer) {
            long id = ((Number) value).longValue();
            return id > 0 ? id : null;
        }
        return null;
    }

    public static String url(CicdBuildAttempt attempt, long id) {
        var repo = attempt.pipeline.repositoryIntegration;
        return "https://github.com/" + repo.ownerName + "/" + repo.repoName + "/actions/runs/" + id;
    }

    public static boolean matches(CicdBuildAttempt attempt, Map<?, ?> run) {
        if (run == null || attempt.executionProvider != ExecutionProvider.GITHUB_ACTIONS
                || !"workflow_dispatch".equals(run.get("event"))
                || !attempt.build.branch.equals(run.get("head_branch"))
                || !(run.get("repository") instanceof Map<?, ?> repository)
                || !attempt.pipeline.repositoryIntegration.externalRepoId.equals(String.valueOf(repository.get("id")))) {
            return false;
        }
        String workflow = GitHubApiClient.workflowIdentifier(attempt.pipeline.workflowOrJobIdentifier);
        if (workflow.matches("[0-9]+")) {
            if (!workflow.equals(String.valueOf(run.get("workflow_id")))) {
                return false;
            }
        } else if (!(run.get("path") instanceof String path)
                || !path.split("@", 2)[0].equals(".github/workflows/" + workflow)) {
            return false;
        }

        // GitHub's name is static. Our run-name appears in display_title.
        String title = String.valueOf(run.get("display_title"));
        boolean titleMatches = title.equals("NeuroForge " + attempt.correlationUuid);
        Object input = run.get("inputs") instanceof Map<?, ?> inputs ? inputs.get("neuroforge_correlation_uuid") : null;
        if (input != null && !attempt.correlationUuid.equals(input)) {
            return false;
        }
        if (title.matches("NeuroForge [0-9a-fA-F-]{36}") && !titleMatches) {
            return false;
        }
        return attempt.githubRunId != null
                ? attempt.githubRunId.equals(positiveId(run.get("id")))
                : titleMatches || input != null;
    }

    public static GitHubWorkflowRun verified(CicdBuildAttempt attempt, Map<?, ?> run) {
        if (!matches(attempt, run)) {
            return null;
        }
        Long id = positiveId(run.get("id"));
        Long number = positiveId(run.get("run_attempt"));
        if (id == null || number == null || number > Integer.MAX_VALUE
                || (attempt.githubRunAttempt != null && number < attempt.githubRunAttempt)) {
            return null;
        }
        BuildStatus status = switch (String.valueOf(run.get("status"))) {
            case "queued", "waiting", "requested", "pending" -> BuildStatus.QUEUED;
            case "in_progress" -> BuildStatus.IN_PROGRESS;
            case "completed" -> switch (String.valueOf(run.get("conclusion"))) {
                case "success" -> BuildStatus.SUCCEEDED;
                case "cancelled" -> BuildStatus.CANCELLED;
                case "failure", "timed_out", "action_required", "startup_failure", "stale" -> BuildStatus.FAILED;
                default -> null;
            };
            default -> null;
        };
        if (status == null || (status == BuildStatus.QUEUED && attempt.status == BuildStatus.IN_PROGRESS
                && (attempt.githubRunAttempt == null || number.equals(attempt.githubRunAttempt.longValue())))) {
            return null;
        }
        return new GitHubWorkflowRun(id, number.intValue(), status);
    }
}
