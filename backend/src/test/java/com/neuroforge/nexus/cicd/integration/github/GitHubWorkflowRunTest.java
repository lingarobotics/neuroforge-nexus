package com.neuroforge.nexus.cicd.integration.github;

import static org.assertj.core.api.Assertions.assertThat;

import com.neuroforge.nexus.cicd.domain.CicdBuild;
import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdEnums.BuildStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import com.neuroforge.nexus.cicd.domain.PipelineConfiguration;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GitHubWorkflowRunTest {
    private final CicdBuildAttempt attempt = new CicdBuildAttempt();
    private final Map<String, Object> run = new HashMap<>();

    @BeforeEach
    void setUp() {
        attempt.executionProvider = ExecutionProvider.GITHUB_ACTIONS;
        attempt.build = new CicdBuild();
        attempt.build.branch = "main";
        attempt.pipeline = new PipelineConfiguration();
        attempt.pipeline.workflowOrJobIdentifier = "ci.yml";
        attempt.pipeline.repositoryIntegration = new RepositoryIntegration();
        attempt.pipeline.repositoryIntegration.externalRepoId = "42";
        attempt.correlationUuid = UUID.randomUUID().toString();
        run.putAll(Map.of("id", 17, "run_attempt", 2, "status", "queued", "event", "workflow_dispatch",
                "path", ".github/workflows/ci.yml@main", "repository", Map.of("id", 42), "head_branch", "main",
                "display_title", "NeuroForge " + attempt.correlationUuid));
    }

    @ParameterizedTest
    @CsvSource({"queued,,QUEUED", "waiting,,QUEUED", "pending,,QUEUED", "in_progress,,IN_PROGRESS",
            "completed,success,SUCCEEDED", "completed,failure,FAILED", "completed,cancelled,CANCELLED",
            "completed,timed_out,FAILED"})
    void mapsKnownProviderStates(String status, String conclusion, BuildStatus expected) {
        run.put("status", status);
        run.put("conclusion", conclusion);
        assertThat(GitHubWorkflowRun.verified(attempt, run)).isEqualTo(new GitHubWorkflowRun(17L, 2, expected));
    }

    @Test
    void rejectsIncompleteDetailsAndWrongExecution() {
        Map.<String, Object>of("id", 0, "run_attempt", 0, "event", "push", "head_branch", "develop",
                "path", ".github/workflows/other.yml", "repository", Map.of("id", 52), "status", "new_state",
                "inputs", Map.of("neuroforge_correlation_uuid", UUID.randomUUID().toString()))
                .forEach((key, value) -> {
                    var other = new HashMap<>(run);
                    other.put(key, value);
                    assertThat(GitHubWorkflowRun.verified(attempt, other)).as(key).isNull();
                });
        run.put("status", "completed");
        assertThat(GitHubWorkflowRun.verified(attempt, run)).isNull();
        run.put("conclusion", "unknown");
        assertThat(GitHubWorkflowRun.verified(attempt, run)).isNull();
        run.remove("id");
        assertThat(GitHubWorkflowRun.verified(attempt, run)).isNull();
    }

    @Test
    void requiresExactMarkerOrInputForDiscoveryAndRejectsContradictions() {
        run.put("name", attempt.correlationUuid);
        run.put("display_title", "NeuroForge " + attempt.correlationUuid + "x");
        assertThat(GitHubWorkflowRun.matches(attempt, run)).isFalse();
        run.put("display_title", "Static CI");
        run.put("inputs", Map.of("neuroforge_correlation_uuid", attempt.correlationUuid));
        assertThat(GitHubWorkflowRun.matches(attempt, run)).isTrue();
        run.put("display_title", "NeuroForge " + UUID.randomUUID());
        assertThat(GitHubWorkflowRun.matches(attempt, run)).isFalse();
        attempt.githubRunId = 17L;
        assertThat(GitHubWorkflowRun.matches(attempt, run)).isFalse();
    }

    @Test
    void rejectsStaleUpdatesButAllowsANewerRunAttempt() {
        attempt.githubRunId = 18L;
        assertThat(GitHubWorkflowRun.verified(attempt, run)).isNull();
        attempt.githubRunId = 17L;
        attempt.status = BuildStatus.IN_PROGRESS;
        attempt.githubRunAttempt = 3;
        assertThat(GitHubWorkflowRun.verified(attempt, run)).isNull();
        attempt.githubRunAttempt = 2;
        assertThat(GitHubWorkflowRun.verified(attempt, run)).isNull();
        attempt.githubRunAttempt = 1;
        assertThat(GitHubWorkflowRun.verified(attempt, run).number()).isEqualTo(2);
    }
}
