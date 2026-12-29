package com.neuroforge.nexus.cicd.integration.sonarqube;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.CicdEnums.*;
import com.neuroforge.nexus.cicd.domain.CodeAnalysisRun;
import com.neuroforge.nexus.cicd.domain.SonarQubeAnalysis;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.domain.SonarQubeProjectAssociation;
import com.neuroforge.nexus.cicd.security.CredentialEncryptionService;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import jakarta.persistence.EntityManager;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:sonarRotation;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.default_schema=",
        "spring.flyway.enabled=false", "kafka.task-events.enabled=false",
        "admin-transfer.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "cicd.credential-encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="
})
@Transactional
class SonarQubeCredentialRotationTest {
    private static final String BASE = "http://localhost:9000";
    private static final String KEY = "neuroforge-nexus";
    private static final String ACCOUNT = "neuroforge-integration";
    private static final String PROJECT = "/api/components/show?component=" + KEY;
    private static final String CONNECTION = "/api/v1/cicd/connections/{id}/";
    private static final String BODY = "{\"secretCredential\":\"candidate\"}";
    @Autowired WebApplicationContext context;
    @Autowired EntityManager em;
    @Autowired CredentialEncryptionService encryption;
    @Autowired CicdProperties properties;
    @Autowired SonarQubeApiClient sonar;
    @MockitoBean OutboundConnectionGuard guard;

    private MockMvc mvc;
    private MockRestServiceServer server;
    private Map<Long, CicdProperties.SonarAccount> policies;
    private ProviderConnection connection;
    private SonarQubeProjectAssociation mapping;
    private String original;
    private String webhook;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        when(guard.buildSecureRestClient(BASE, true)).thenReturn(builder.build());

        var admin = user("admin", AppRole.ADMIN);
        user("reader", AppRole.DEVELOPER);
        var project = new Project();
        project.name = "Fixture";
        project.owner = admin;
        em.persist(project);
        var repo = new RepositoryIntegration();
        repo.project = project;
        repo.providerType = RepositoryProviderType.GITHUB;
        repo.ownerName = "owner";
        repo.repoName = "app";
        repo.externalRepoId = "123";
        repo.fullName = "owner/app";
        repo.htmlUrl = "https://example.test/owner/app";
        repo.registeredBy = repo.responsibleEmployee = repo.pmOwner = admin;
        em.persist(repo);

        connection = new ProviderConnection();
        connection.name = "Test SonarQube";
        connection.providerType = ProviderType.SONARQUBE;
        connection.baseUrl = BASE;
        connection.authType = "TOKEN";
        connection.status = ConnectionStatus.ACTIVE;
        connection.privateHost = connection.hostApproved = true;
        connection.encryptedCredentials = original = encryption.encrypt("old");
        connection.encryptedWebhookSecret = webhook = encryption.encrypt("webhook");
        connection.createdBy = admin;
        connection.lastHealthStatus = HealthStatus.HEALTHY;
        em.persist(connection);
        mapping = new SonarQubeProjectAssociation();
        mapping.project = project;
        mapping.connection = connection;
        mapping.repositoryIntegration = repo;
        mapping.sonarProjectKey = mapping.sonarProjectName = KEY;
        mapping.associatedBy = admin;
        em.persist(mapping);
        em.flush();
        policies = properties.getSonarAccounts();
        var policy = policies.get(8L);
        assertThat(policy).isEqualTo(new CicdProperties.SonarAccount(BASE, ACCOUNT, KEY, "http://nexus-sonarqube:9000"));
        properties.setSonarAccounts(Map.of(connection.id, policy));
    }

    private UserAccount user(String id, AppRole role) {
        var user = new UserAccount();
        user.userId = user.keycloakSubject = user.name = id;
        user.email = id + "@example.test";
        user.role = role;
        user.employmentStatus = EmploymentStatus.ACTIVE;
        em.persist(user);
        return user;
    }

    @AfterEach
    void restore() {
        if (policies != null) properties.setSonarAccounts(policies);
        server.verify();
    }

    private void expectGet(String path, String fixture, ResponseCreator response) {
        server.expect(requestTo(BASE + path)).andExpect(request -> {
            String expected = "Basic " + HttpHeaders.encodeBasicAuth(fixture, "", null);
            assertThat(expected.equals(request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION))).isTrue();
        }).andRespond(response);
    }

    @Test
    void reportUsesStoredAnalysisAndRejectsUnauthorizedOrMismatchedReads() throws Exception {
        var run = new CodeAnalysisRun();
        run.project = mapping.project;
        run.association = mapping;
        run.repositoryIntegration = mapping.repositoryIntegration;
        run.initiatedBy = mapping.associatedBy;
        run.branch = "main";
        run.status = CodeAnalysisRun.RunStatus.COMPLETED;
        run.analysisId = "recorded";
        run.ceTaskId = "task";
        em.persist(run);
        var result = new SonarQubeAnalysis();
        result.association = mapping;
        result.codeAnalysisRun = run;
        result.triggerSource = "STANDALONE";
        result.lifecycleStatus = AnalysisLifecycleStatus.COMPLETED;
        result.evidenceServerId = connection.id;
        result.analysisId = run.analysisId;
        result.ceTaskId = run.ceTaskId;
        em.persist(result);
        em.flush();
        String path = "/api/v1/code-analysis/projects/" + run.project.id + "/runs/" + run.id + "/report/";
        expectGet("/api/qualitygates/project_status?analysisId=recorded", "old", withSuccess("""
                {"projectStatus":{"status":"OK","conditions":[{"metricKey":"new_violations","comparator":"GT",
                  "actualValue":"0","errorThreshold":"0","status":"OK"}]}}
                """, MediaType.APPLICATION_JSON));
        expectGet("/api/issues/search?components=" + KEY + "&resolved=false&p=2&ps=25", "old", withSuccess("""
                {"paging":{"pageIndex":2,"pageSize":25,"total":26},"issues":[{"project":"neuroforge-nexus",
                "component":"neuroforge-nexus:src/X.java","message":"Check this","line":7,"author":"private-author"}]}
                """, MediaType.APPLICATION_JSON));
        mvc.perform(get(path + "GATE").with(jwt().jwt(j -> j.subject("reader")))).andExpect(status().isForbidden());
        mvc.perform(get(path + "GATE").param("analysisId", "other").with(jwt().jwt(j -> j.subject("admin"))))
                .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.data.rows[0].errorThreshold").value("0"));
        String body = mvc.perform(get(path + "ISSUES?page=2").with(jwt().jwt(j -> j.subject("admin"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("src/X.java", "Check this").doesNotContain("private-author");
        result.analysisId = "other";
        em.flush();
        mvc.perform(get(path + "GATE").with(jwt().jwt(j -> j.subject("admin")))).andExpect(status().isConflict());
    }

    private void probes(String failure) {
        if ("unauthenticated".equals(failure)) {
            expectGet("/api/authentication/validate", "candidate", withStatus(HttpStatus.UNAUTHORIZED));
            return;
        }
        expectGet("/api/authentication/validate", "candidate",
                withSuccess("{\"valid\":" + !"invalid".equals(failure) + "}", MediaType.APPLICATION_JSON));
        if ("invalid".equals(failure)) return;
        String login = "identity".equals(failure) ? "different" : ACCOUNT;
        expectGet("/api/users/current", "candidate", withSuccess("{\"login\":\"" + login + "\"}", MediaType.APPLICATION_JSON));
        if ("identity".equals(failure)) return;
        String key = "wrong-key".equals(failure) ? "different" : KEY;
        expectGet(PROJECT, "candidate", switch (failure) {
            case "denied" -> withStatus(HttpStatus.FORBIDDEN).body("private upstream detail");
            case "redirect" -> withStatus(HttpStatus.FOUND).location(java.net.URI.create("https://other.test"));
            default -> withSuccess("{\"component\":{\"key\":\"" + key + "\",\"qualifier\":\"TRK\"}}",
                    MediaType.APPLICATION_JSON);
        });
    }

    private String rotate(String subject, String body, int statusCode) throws Exception {
        return mvc.perform(post(CONNECTION + "rotate-secret", connection.id)
                        .with(jwt().jwt(j -> j.subject(subject)))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(statusCode)).andReturn().getResponse().getContentAsString();
    }

    @Test
    void validatesBeforeSavingThenUsesEncryptedReplacementForHealthMeasuresTaskAndGate() throws Exception {
        probes("ok");
        probes("ok");
        expectGet("/api/measures/component?component=" + KEY
                + "&metricKeys=bugs,vulnerabilities,code_smells,coverage,duplicated_lines_density,sqale_rating",
                "candidate", withSuccess("{\"component\":{\"key\":\"" + KEY + "\"}}", MediaType.APPLICATION_JSON));
        expectGet("/api/ce/task?id=fixture-task", "candidate", withSuccess("""
                {"task":{"id":"fixture-task","status":"SUCCESS","componentKey":"neuroforge-nexus",
                "analysisId":"fixture-analysis"}}
                """, MediaType.APPLICATION_JSON));
        expectGet("/api/qualitygates/project_status?analysisId=fixture-analysis", "candidate",
                withSuccess("{\"projectStatus\":{\"status\":\"OK\"}}", MediaType.APPLICATION_JSON));
        assertThat(rotate("admin", BODY, 200)).doesNotContain("candidate", original, webhook);
        em.flush();
        em.clear();
        var saved = em.find(ProviderConnection.class, connection.id);
        assertThat(saved.encryptedCredentials).isNotEqualTo(original).isNotEqualTo("candidate");
        assertThat(encryption.decrypt(saved.encryptedCredentials)).isEqualTo("candidate");
        assertThat(saved.encryptedWebhookSecret).isEqualTo(webhook);
        assertThat(saved.credentialRotatedAt).isNotNull();
        assertThat(saved.lastHealthStatus).isEqualTo(HealthStatus.UNKNOWN);
        mvc.perform(post(CONNECTION + "health-check", connection.id).with(jwt().jwt(j -> j.subject("admin"))))
                .andExpect(status().isOk());
        assertThat(saved.lastHealthStatus).isEqualTo(HealthStatus.HEALTHY);
        mvc.perform(get("/api/v1/code-analysis/projects/{p}/associations/{a}/measures", mapping.project.id, mapping.id)
                .with(jwt().jwt(j -> j.subject("admin")))).andExpect(status().isOk());

        var task = (Map<?, ?>) sonar.getCeTask(saved, "fixture-task").get("task");
        assertThat(task.get("componentKey")).isEqualTo(KEY);
        assertThat(task.get("status")).isEqualTo("SUCCESS");
        var gate = sonar.getQualityGateByAnalysisId(saved, (String) task.get("analysisId"));
        assertThat(gate.get("projectStatus")).isEqualTo(Map.of("status", "OK"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid", "identity", "unauthenticated", "denied", "wrong-key", "redirect"})
    void failedValidationPreservesBothCredentials(String failure) throws Exception {
        probes(failure);
        int expected = switch (failure) {
            case "invalid", "identity" -> 400;
            case "wrong-key" -> 409;
            default -> 502;
        };
        assertThat(rotate("admin", BODY, expected)).contains("SonarQube")
                .doesNotContain("identity provider", "private upstream detail", "candidate");
        assertThat(connection.encryptedCredentials).isEqualTo(original);
        assertThat(connection.encryptedWebhookSecret).isEqualTo(webhook);
        assertThat(connection.credentialRotatedAt).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"revoked", "unapproved", "destination", "mapping", "empty", "unauthorized"})
    void refusesUnsafeReplacementBeforeContactingServer(String scenario) throws Exception {
        switch (scenario) {
            case "revoked" -> connection.status = ConnectionStatus.REVOKED;
            case "unapproved" -> connection.hostApproved = false;
            case "destination" -> connection.baseUrl = "https://other.test";
            case "mapping" -> mapping.sonarProjectKey = "different";
        }
        em.flush();
        rotate("unauthorized".equals(scenario) ? "reader" : "admin", "empty".equals(scenario) ? "{}" : BODY,
                "unauthorized".equals(scenario) ? 403 : "empty".equals(scenario) ? 400 : 409);
        verifyNoInteractions(guard);
        assertThat(connection.encryptedCredentials).isEqualTo(original);
    }

    @Test
    void projectDenialIsNotAKeycloakProvisioningError() throws Exception {
        expectGet("/api/measures/component?component=" + KEY
                + "&metricKeys=bugs,vulnerabilities,code_smells,coverage,duplicated_lines_density,sqale_rating",
                "old", withStatus(HttpStatus.FORBIDDEN).body("private upstream detail"));
        var result = mvc.perform(get("/api/v1/code-analysis/projects/{p}/associations/{a}/measures", mapping.project.id,
                        mapping.id).with(jwt().jwt(j -> j.subject("admin"))))
                .andExpect(status().isBadGateway()).andReturn().getResponse();
        assertThat(result.getContentAsString()).contains("SonarQube denied access")
                .doesNotContain("identity provider", "Keycloak", "private upstream detail");
    }
}
