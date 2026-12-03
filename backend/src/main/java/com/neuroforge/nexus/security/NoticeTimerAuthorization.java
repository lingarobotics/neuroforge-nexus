package com.neuroforge.nexus.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

@Component("noticeTimerAuthorization")
public class NoticeTimerAuthorization {
    private final String clientId;

    public NoticeTimerAuthorization(@Value("${notice.timer.client-id}") String clientId) {
        this.clientId = clientId;
    }

    public boolean isScheduler(Authentication authentication) {
        return authentication instanceof JwtAuthenticationToken jwt
                && clientId.equals(jwt.getToken().getClaimAsString("azp"));
    }
}
