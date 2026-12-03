package com.neuroforge.keycloak.brevo;

import org.keycloak.email.EmailException;
import org.keycloak.email.EmailSenderProvider;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

public final class BrevoEmailSenderProvider implements EmailSenderProvider {
    static final URI BREVO_ENDPOINT = URI.create("https://api.brevo.com/v3/smtp/email");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    private final HttpClient httpClient;
    private final URI endpoint;
    private final String apiKey;
    private final String senderEmail;
    private final String senderName;

    BrevoEmailSenderProvider(String apiKey, String senderEmail, String senderName) {
        this(HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build(), BREVO_ENDPOINT,
                apiKey, senderEmail, senderName);
    }

    BrevoEmailSenderProvider(HttpClient httpClient, URI endpoint, String apiKey,
                             String senderEmail, String senderName) {
        this.httpClient = httpClient;
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.senderEmail = senderEmail;
        this.senderName = senderName;
    }

    @Override
    public void send(Map<String, String> config, String address, String subject,
                     String textBody, String htmlBody) throws EmailException {
        requireConfigured(apiKey, "BREVO_API_KEY");
        requireConfigured(senderEmail, "BREVO_SENDER_EMAIL");
        requireConfigured(senderName, "BREVO_SENDER_NAME");
        requireConfigured(address, "recipient email");
        requireConfigured(subject, "subject");

        String payload = createPayload(address, subject, textBody, htmlBody);
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(REQUEST_TIMEOUT)
                .header("api-key", apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new EmailException("Brevo email request failed with HTTP status "
                        + response.statusCode());
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new EmailException("Brevo email request was interrupted");
        } catch (IOException exception) {
            throw new EmailException("Brevo email request could not be completed");
        }
    }

    @Override
    public void close() {
    }

    private static void requireConfigured(String value, String setting) throws EmailException {
        if (value == null || value.isBlank()) {
            throw new EmailException("Required email setting is missing: " + setting);
        }
    }

    private String createPayload(String address, String subject, String textBody, String htmlBody) {
        StringBuilder json = new StringBuilder(256)
                .append("{\"sender\":{\"email\":").append(quote(senderEmail))
                .append(",\"name\":").append(quote(senderName))
                .append("},\"to\":[{\"email\":").append(quote(address))
                .append("}],\"subject\":").append(quote(subject));
        if (textBody != null) {
            json.append(",\"textContent\":").append(quote(textBody));
        }
        if (htmlBody != null) {
            json.append(",\"htmlContent\":").append(quote(htmlBody));
        }
        return json.append('}').toString();
    }

    private static String quote(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            switch (character) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (character < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) character));
                    } else {
                        escaped.append(character);
                    }
                }
            }
        }
        return escaped.append('"').toString();
    }
}
