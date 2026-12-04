package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class KeycloakAdminClientTest {
    @Test
    void createsNewInitialAdminWithoutCredentialsAndRequiresKeycloakHostedSetup() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo(
                        "http://keycloak.test/admin/realms/neuroforge-nexus/users?email=admin@example.test&exact=true"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://keycloak.test/admin/realms/neuroforge-nexus/users"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {
                          "username":"admin@example.test",
                          "email":"admin@example.test",
                          "emailVerified":false,
                          "enabled":true,
                          "firstName":"Initial",
                          "lastName":"Administrator",
                          "requiredActions":["UPDATE_PASSWORD"],
                          "attributes":{"neuroforgeInitialAdminSetup":["true"]}
                        }
                        """, true))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .header("Location", "http://keycloak.test/admin/realms/neuroforge-nexus/users/subject-admin"));

        var provisioned = client.provisionOrAdoptInitialAdmin(
                "admin@example.test", "Initial Administrator", "");

        assertEquals("subject-admin", provisioned.subject());
        assertEquals("Initial Administrator", provisioned.displayName());
        assertEquals(false, provisioned.adoptedExistingIdentity());
        server.verify();
    }

    @Test
    void reusesOnlyThePendingInitialAdminIdentityCreatedByBootstrap() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo(
                        "http://keycloak.test/admin/realms/neuroforge-nexus/users?email=admin@example.test&exact=true"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        [{
                          "id":"pending-admin",
                          "email":"admin@example.test",
                          "enabled":true,
                          "firstName":"Initial",
                          "lastName":"Administrator",
                          "attributes":{"neuroforgeInitialAdminSetup":["true"]}
                        }]
                        """, MediaType.APPLICATION_JSON));

        var provisioned = client.provisionOrAdoptInitialAdmin(
                "admin@example.test", "Initial Administrator", "");

        assertEquals("pending-admin", provisioned.subject());
        assertEquals(false, provisioned.adoptedExistingIdentity());
        server.verify();
    }

    @Test
    void rejectsUnapprovedExistingKeycloakIdentityWhenSubjectIsNotConfigured() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo(
                        "http://keycloak.test/admin/realms/neuroforge-nexus/users?email=admin@example.test&exact=true"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        [{"id":"unrelated-subject","email":"admin@example.test"}]
                        """, MediaType.APPLICATION_JSON));

        assertThrows(
                IllegalStateException.class,
                () -> client.provisionOrAdoptInitialAdmin(
                        "admin@example.test", "Initial Administrator", ""));
        server.verify();
    }

    @Test
    void adoptsApprovedExistingKeycloakIdentityWithoutOverwritingPassword() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo(
                        "http://keycloak.test/admin/realms/neuroforge-nexus/users/89f28c99-d62f-4c49-a50c-58d67f7896a3"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                          "id":"89f28c99-d62f-4c49-a50c-58d67f7896a3",
                          "username":"lingarobotics@gmail.com",
                          "email":"lingarobotics@gmail.com",
                          "firstName":"Ramalingam",
                          "lastName":"J",
                          "enabled":true,
                          "emailVerified":false,
                          "requiredActions":["CONFIGURE_TOTP","VERIFY_EMAIL","UPDATE_PASSWORD"]
                        }
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(
                        "http://keycloak.test/admin/realms/neuroforge-nexus/users/89f28c99-d62f-4c49-a50c-58d67f7896a3"))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("""
                        {
                          "username":"lingarobotics@gmail.com",
                          "email":"lingarobotics@gmail.com",
                          "firstName":"Ramalingam",
                          "lastName":"J",
                          "enabled":true,
                          "emailVerified":true,
                          "requiredActions":["CONFIGURE_TOTP"]
                        }
                        """, true))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        var adopted = client.provisionOrAdoptInitialAdmin(
                "lingarobotics@gmail.com",
                "Initial Administrator",
                "89f28c99-d62f-4c49-a50c-58d67f7896a3");

        assertEquals("89f28c99-d62f-4c49-a50c-58d67f7896a3", adopted.subject());
        assertEquals("Ramalingam J", adopted.displayName());
        assertEquals(true, adopted.adoptedExistingIdentity());
        server.verify();
    }

    @Test
    void adoptsCleanExistingKeycloakIdentityWithoutIssuingUnnecessaryPut() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo(
                        "http://keycloak.test/admin/realms/neuroforge-nexus/users/89f28c99-d62f-4c49-a50c-58d67f7896a3"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                          "id":"89f28c99-d62f-4c49-a50c-58d67f7896a3",
                          "username":"ADMIN-00001",
                          "email":"lingarobotics@gmail.com",
                          "firstName":"Ramalingam",
                          "lastName":"J",
                          "enabled":true,
                          "emailVerified":true,
                          "requiredActions":[]
                        }
                        """, MediaType.APPLICATION_JSON));

        var adopted = client.provisionOrAdoptInitialAdmin(
                "lingarobotics@gmail.com",
                "Initial Administrator",
                "89f28c99-d62f-4c49-a50c-58d67f7896a3");

        assertEquals("89f28c99-d62f-4c49-a50c-58d67f7896a3", adopted.subject());
        assertEquals(true, adopted.adoptedExistingIdentity());
        server.verify();
    }

    @Test
    void rejectsAdoptionWhenApprovedSubjectEmailMismatches() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo(
                        "http://keycloak.test/admin/realms/neuroforge-nexus/users/89f28c99-d62f-4c49-a50c-58d67f7896a3"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                          "id":"89f28c99-d62f-4c49-a50c-58d67f7896a3",
                          "username":"other@example.test",
                          "email":"other@example.test",
                          "enabled":true
                        }
                        """, MediaType.APPLICATION_JSON));

        assertThrows(
                IllegalStateException.class,
                () -> client.provisionOrAdoptInitialAdmin(
                        "lingarobotics@gmail.com",
                        "Initial Administrator",
                        "89f28c99-d62f-4c49-a50c-58d67f7896a3"));
        server.verify();
    }

    @Test
    void adminProvisioningDoesNotAssignVerificationOrPasswordUpdateActions() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo("http://keycloak.test/admin/realms/neuroforge-nexus/users"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {
                          "username":"employee@example.test",
                          "email":"employee@example.test",
                          "emailVerified":false,
                          "enabled":true,
                          "firstName":"Asha",
                          "lastName":"Rao"
                        }
                        """, true))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .header("Location", "http://keycloak.test/admin/realms/neuroforge-nexus/users/subject-2"));

        assertEquals("subject-2", client.createUser("Asha Rao", "employee@example.test"));
        server.verify();
    }

    @Test
    void createsNewProvisionedUsersWithEmployeeIdAsTheirKeycloakUsername() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo("http://keycloak.test/admin/realms/neuroforge-nexus/users"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {
                          "username":"DEVELOPER-00001",
                          "email":"employee@example.test",
                          "emailVerified":false,
                          "enabled":true,
                          "firstName":"Asha",
                          "lastName":"Rao"
                        }
                        """, true))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .header("Location", "http://keycloak.test/admin/realms/neuroforge-nexus/users/subject-3"));

        assertEquals("subject-3", client.createUser(
                "Asha Rao", "employee@example.test", "DEVELOPER-00001"));
        server.verify();
    }

    @Test
    void synchronizesExistingKeycloakUsersToTheirStableEmployeeId() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo("http://keycloak.test/admin/realms/neuroforge-nexus/users/subject-4"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"username\":\"employee@example.test\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://keycloak.test/admin/realms/neuroforge-nexus/users/subject-4"))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("{\"username\":\"TESTER-00009\"}", true))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        client.ensureUsername("subject-4", "TESTER-00009");
        server.verify();
    }

    @Test
    void transferProvisioningCreatesPasswordlessIdentityBoundToItsInvitation() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo("http://keycloak.test/admin/realms/neuroforge-nexus/users"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {
                          "username":"new-admin@example.test",
                          "email":"new-admin@example.test",
                          "emailVerified":false,
                          "enabled":true,
                          "firstName":"Asha",
                          "lastName":"Rao",
                          "requiredActions":["UPDATE_PASSWORD"],
                          "attributes":{"neuroforgeAdminTransferRequestId":["17"]}
                        }
                        """, true))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .header("Location", "http://keycloak.test/admin/realms/neuroforge-nexus/users/subject-5"));

        assertEquals("subject-5", client.createTransferUser(
                "Asha Rao", "new-admin@example.test", 17L));
        server.verify();
    }

    @Test
    void findsOnlyEnabledTransferIdentityMarkedForTheSameInvitation() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo(
                        "http://keycloak.test/admin/realms/neuroforge-nexus/users?email=new-admin@example.test&exact=true"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        [{
                          "id":"pending-transfer-user",
                          "email":"new-admin@example.test",
                          "enabled":true,
                          "attributes":{"neuroforgeAdminTransferRequestId":["17"]}
                        }]
                        """, MediaType.APPLICATION_JSON));

        assertEquals(
                "pending-transfer-user",
                client.findPendingTransferUser("new-admin@example.test", 17L).orElseThrow());
        server.verify();
    }

    @Test
    void sendsKeycloakHostedPasswordSetupActionToConfiguredClientAndRedirect() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = client(builder);
        expectServiceToken(server);
        server.expect(requestTo(org.hamcrest.Matchers.hasToString(
                        org.hamcrest.Matchers.containsString("/users/subject-1/execute-actions-email?lifespan=900"))))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("[\"UPDATE_PASSWORD\"]", true))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        client.sendExecuteActionsEmail(
                "subject-1",
                java.util.List.of("UPDATE_PASSWORD"),
                900,
                "neuroforge-client",
                "http://localhost:4200/login");
        server.verify();
    }

    @Test
    void preservesRelativeAuthPathAndNormalizesTrailingSlashForTokenAndAdminRequests() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminClient client = new KeycloakAdminClient(
                builder,
                "http://keycloak.test/auth/",
                "neuroforge-nexus",
                "neuroforge-backend",
                "test-client-secret");
        server.expect(requestTo("http://keycloak.test/auth/realms/neuroforge-nexus/protocol/openid-connect/token"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        "{\"access_token\":\"test-token\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://keycloak.test/auth/admin/realms/neuroforge-nexus/users"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .header("Location", "http://keycloak.test/auth/admin/realms/neuroforge-nexus/users/subject-9"));

        assertEquals("subject-9", client.createUser("Neha Patel", "neha@example.test", "DEVELOPER-00009"));
        server.verify();
    }

    private static KeycloakAdminClient client(RestClient.Builder builder) {
        return new KeycloakAdminClient(
                builder, "http://keycloak.test", "neuroforge-nexus", "neuroforge-backend", "test-client-secret");
    }

    private static void expectServiceToken(MockRestServiceServer server) {
        server.expect(requestTo("http://keycloak.test/realms/neuroforge-nexus/protocol/openid-connect/token"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        "{\"access_token\":\"test-token\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
    }
}
