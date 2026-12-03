package com.neuroforge.nexus.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class SecurityConfigurationTest {
    @Test
    void acceptsValidIdentityClaimsWhenEmailIsNotVerified() {
        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("subject-1")
                .claim("email", "developer@example.test")
                .claim("email_verified", false)
                .audience(List.of("neuroforge-api"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();

        assertFalse(SecurityConfiguration.requiredClaimsValidator(
                "neuroforge-api", "neuroforge-notice-scheduler").validate(token).hasErrors());
    }

    @Test
    void continuesToRejectTokensMissingTheApiAudience() {
        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("subject-1")
                .claim("email", "developer@example.test")
                .audience(List.of("another-api"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();

        assertTrue(SecurityConfiguration.requiredClaimsValidator(
                "neuroforge-api", "neuroforge-notice-scheduler").validate(token).hasErrors());
    }
}
