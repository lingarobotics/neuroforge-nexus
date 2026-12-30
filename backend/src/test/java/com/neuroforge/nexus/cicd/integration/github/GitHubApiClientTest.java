package com.neuroforge.nexus.cicd.integration.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GitHubApiClientTest {
    @Test
    void requestsDispatchDetailsAndHandlesEmptyAcceptanceAndFilteredDiscovery() {
        String base = "https://api.github.com";
        String dispatch = base + "/repos/org/app/actions/workflows/ci.yml/dispatches";
        var builder = RestClient.builder().baseUrl(base);
        var server = MockRestServiceServer.bindTo(builder).build();
        var guard = mock(OutboundConnectionGuard.class);
        when(guard.buildSecureRestClient(base, false)).thenReturn(builder.build());
        var github = new GitHubApiClient(guard, new CicdProperties());

        server.expect(requestTo(dispatch)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"ref":"main","return_run_details":true,"inputs":{"neuroforge_correlation_uuid":"correlation"}}
                        """))
                .andRespond(withSuccess("{\"workflow_run_id\":9000000000}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(dispatch)).andRespond(withNoContent());
        server.expect(method(HttpMethod.GET)).andExpect(queryParam("event", "workflow_dispatch"))
                .andExpect(queryParam("branch", "main")).andExpect(queryParam("page", "1"))
                .andExpect(request -> assertThat(request.getURI().getPath()).isEqualTo("/repos/org/app/actions/workflows/ci.yml/runs"))
                .andRespond(withSuccess("{\"total_count\":1,\"workflow_runs\":[{\"id\":25}]}", MediaType.APPLICATION_JSON));

        var response = github.dispatchWorkflow(base, "stub", "org", "app", ".github/workflows/ci.yml", "main",
                Map.of("neuroforge_correlation_uuid", "correlation"));
        assertThat(response).containsEntry("workflow_run_id", 9000000000L);
        assertThat(github.dispatchWorkflow(base, "stub", "org", "app", "ci.yml", "main", Map.of())).isNull();
        assertThat(github.listWorkflowRuns(base, "stub", "org", "app", "ci.yml", "main", Instant.EPOCH))
                .singleElement().satisfies(run -> assertThat(run).containsEntry("id", 25));
        server.verify();
    }
}
