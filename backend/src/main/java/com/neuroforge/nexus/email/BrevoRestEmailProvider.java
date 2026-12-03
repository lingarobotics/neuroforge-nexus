package com.neuroforge.nexus.email;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class BrevoRestEmailProvider implements EmailProvider {
    private static final String API_URL = "https://api.brevo.com/v3/smtp/email";

    private final RestClient restClient;
    private final String apiKey;
    private final String senderEmail;
    private final String senderName;

    public BrevoRestEmailProvider(
            RestClient.Builder builder,
            @Value("${brevo.api-key:}") String apiKey,
            @Value("${brevo.sender-email:}") String senderEmail,
            @Value("${brevo.sender-name:NeuroForge Nexus}") String senderName) {
        this.restClient = builder.build();
        this.apiKey = apiKey;
        this.senderEmail = senderEmail;
        this.senderName = senderName;
    }

    @Override
    public String sendHtmlEmail(String toAddress, String subject, String htmlBody, String plainTextBody) {
        if (apiKey.isBlank() || senderEmail.isBlank()) {
            throw new IllegalStateException("Brevo API key and verified sender email must be configured");
        }
        BrevoRequest payload = new BrevoRequest(
                new Sender(senderEmail, senderName),
                List.of(new Recipient(toAddress)),
                subject,
                htmlBody,
                plainTextBody);
        try {
            BrevoResponse response = restClient.post()
                    .uri(API_URL)
                    .header("api-key", apiKey)
                    .body(payload)
                    .retrieve()
                    .body(BrevoResponse.class);
            return response != null ? response.messageId() : null;
        } catch (RestClientResponseException exception) {
            throw new EmailDeliveryException(
                    "Brevo transactional email request failed with HTTP " + exception.getStatusCode().value(),
                    exception);
        } catch (RestClientException exception) {
            throw new EmailDeliveryException("Brevo transactional email request failed", exception);
        }
    }

    private record Sender(String email, String name) {
    }

    private record Recipient(String email) {
    }

    private record BrevoRequest(
            Sender sender,
            List<Recipient> to,
            String subject,
            String htmlContent,
            String textContent) {
    }

    private record BrevoResponse(String messageId) {
    }
}
