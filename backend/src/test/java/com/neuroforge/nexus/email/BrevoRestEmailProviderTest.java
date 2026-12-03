package com.neuroforge.nexus.email;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class BrevoRestEmailProviderTest {
    @Test
    void postsVerifiedSenderAndResolvedRecipientAndReturnsMessageId() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BrevoRestEmailProvider provider = new BrevoRestEmailProvider(
                builder, "test-api-key", "verified@example.com", "NeuroForge Nexus");
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("api-key", "test-api-key"))
                .andExpect(content().json("""
                        {
                          "sender": {"email":"verified@example.com","name":"NeuroForge Nexus"},
                          "to": [{"email":"employee@example.com"}],
                          "subject":"Notice",
                          "htmlContent":"<p>hello</p>",
                          "textContent":"hello"
                        }
                        """))
                .andRespond(withSuccess("{\"messageId\":\"<brevo-123>\"}", MediaType.APPLICATION_JSON));

        assertEquals("<brevo-123>", provider.sendHtmlEmail(
                "employee@example.com", "Notice", "<p>hello</p>", "hello"));
        server.verify();
    }

    @Test
    void refusesToSendWhenApiKeyOrSenderIsMissing() {
        BrevoRestEmailProvider provider = new BrevoRestEmailProvider(
                RestClient.builder(), "", "", "NeuroForge Nexus");

        assertThrows(IllegalStateException.class,
                () -> provider.sendHtmlEmail("employee@example.com", "Notice", "body", "body"));
    }

    @Test
    void reportsBrevoHttpStatusWithoutExposingResponseBody() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BrevoRestEmailProvider provider = new BrevoRestEmailProvider(
                builder, "test-api-key", "verified@example.com", "NeuroForge Nexus");
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).body("provider details"));

        EmailDeliveryException exception = assertThrows(EmailDeliveryException.class,
                () -> provider.sendHtmlEmail("employee@example.com", "Notice", "body", "body"));

        assertEquals("Brevo transactional email request failed with HTTP 400", exception.getMessage());
        server.verify();
    }
}
