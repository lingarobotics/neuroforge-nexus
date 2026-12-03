package com.neuroforge.nexus.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class NoticeTimerAuthorizationTest {
    private final NoticeTimerAuthorization authorization =
            new NoticeTimerAuthorization("neuroforge-notice-scheduler");

    @Test
    void acceptsOnlyConfiguredSchedulerClient() {
        Jwt schedulerToken = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("azp", "neuroforge-notice-scheduler")
                .build();
        Jwt otherClientToken = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("azp", "other-client")
                .build();

        assertTrue(authorization.isScheduler(new JwtAuthenticationToken(schedulerToken)));
        assertFalse(authorization.isScheduler(new JwtAuthenticationToken(otherClientToken)));
    }
}
