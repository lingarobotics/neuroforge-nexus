package com.neuroforge.nexus.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.web.client.HttpClientErrorException;

class ApiExceptionHandlerTest {
    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void mapsKeycloakDuplicateIdentityToConflict() {
        var response = handler.handleExternalResponse(
                new HttpClientErrorException(HttpStatus.CONFLICT, "Conflict"));

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        ApiExceptionHandler.ErrorResponse body = response.getBody();
        assertNotNull(body);
        assertEquals("CONFLICT", body.error().code());
        assertEquals("An identity with this email already exists in Keycloak", body.message());
    }

    @Test
    void mapsKeycloakPermissionFailuresToBadGateway() {
        var response = handler.handleExternalResponse(
                new HttpClientErrorException(HttpStatus.FORBIDDEN, "Forbidden"));

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertEquals("The identity provider rejected the provisioning request", response.getBody().message());
    }

    @Test
    void mapsMalformedRequestBodiesToBadRequest() {
        var exception = new HttpMessageNotReadableException(
                "invalid body", new MockHttpInputMessage(new byte[0]));
        var response = handler.handleUnreadableBody(exception);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("Request body is missing or invalid", response.getBody().message());
    }

    @Test
    void hidesUnexpectedExceptionDetailsAndReturnsRequestId() {
        var response = handler.handleUnexpected(new IllegalStateException("database password"));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().message().contains("database password"));
        assertEquals(response.getBody().requestId(), response.getHeaders().getFirst("X-Request-Id"));
    }
}
