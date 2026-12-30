package com.neuroforge.nexus.cicd;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:m3webhooksecurity;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=",
        "spring.flyway.enabled=false",
        "admin-transfer.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "cicd.credential-encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "cicd.github-webhook-secret=test-webhook-secret",
        "kafka.task-events.enabled=false"
})
class CicdWebhookFilterChainTest {
    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository users;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void signedPostPassesActualFilterChainAndInvalidSignatureIsRejected() throws Exception {
        String body = "{\"action\":\"ping\"}";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("test-webhook-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        mvc.perform(post("/api/v1/cicd/webhooks/github")
                        .header("X-GitHub-Delivery", UUID.randomUUID().toString())
                        .header("X-GitHub-Event", "ping")
                        .header("X-Hub-Signature-256", signature)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/cicd/webhooks/github")
                        .header("X-GitHub-Delivery", UUID.randomUUID().toString())
                        .header("X-GitHub-Event", "ping")
                        .header("X-Hub-Signature-256", "sha256=bad")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void webhookMethodsAndNormalApiUseTheirOwnRules() throws Exception {
        mvc.perform(get("/api/v1/cicd/webhooks/github")).andExpect(status().isForbidden());
        mvc.perform(options("/api/v1/cicd/webhooks/github")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/projects")).andExpect(status().isUnauthorized());
        UserAccount account = new UserAccount();
        account.userId = "JWT-TEST";
        account.keycloakSubject = "jwt-test-subject";
        account.name = "JWT Test";
        account.email = "jwt-test@example.test";
        account.role = AppRole.DEVELOPER;
        account.employmentStatus = EmploymentStatus.ACTIVE;
        account.credentialStatus = CredentialStatus.ACTIVE;
        users.saveAndFlush(account);
        mvc.perform(get("/api/v1/projects").with(jwt().jwt(token ->
                        token.subject("jwt-test-subject").claim("email", account.email))))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/cicd/webhooks/jenkins")
                        .header("X-Jenkins-Delivery", UUID.randomUUID().toString())
                        .header("X-NeuroForge-Webhook-Secret", "invalid")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/cicd/webhooks/sonarqube")
                        .header("X-SonarQube-Delivery", UUID.randomUUID().toString())
                        .header("X-Sonar-Webhook-HMAC-SHA256", "invalid")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }
}
