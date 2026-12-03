package com.neuroforge.nexus.noticetimer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import org.junit.jupiter.api.Test;

class NoticeTerminationTimerFunctionTest {
    @Test
    void acceptsHttpsEndpointWithoutEmbeddedCredentials() {
        URI endpoint = NoticeTerminationTimerFunction.requireHttps(
                "https://api.example.test/api/v1/internal/notices/terminate-due",
                "NOTICE_TERMINATION_API_URL");

        assertEquals("https", endpoint.getScheme());
        assertEquals("api.example.test", endpoint.getHost());
    }

    @Test
    void rejectsHttpEndpoints() {
        assertThrows(IllegalStateException.class, () -> NoticeTerminationTimerFunction.requireHttps(
                "http://api.example.test/api/v1/internal/notices/terminate-due",
                "NOTICE_TERMINATION_API_URL"));
    }

    @Test
    void rejectsCredentialsEmbeddedInEndpoint() {
        assertThrows(IllegalStateException.class, () -> NoticeTerminationTimerFunction.requireHttps(
                "https://user:secret@api.example.test/api",
                "NOTICE_TERMINATION_API_URL"));
    }
}
