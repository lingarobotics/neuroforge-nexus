package com.neuroforge.nexus.security;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.UserRepository;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

@Service("accessService")
public class AccessService {
    private final UserRepository users;

    public AccessService(UserRepository users) {
        this.users = users;
    }

    public Optional<UserAccount> currentUser(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken jwt)) {
            return Optional.empty();
        }
        return users.findByKeycloakSubject(jwt.getToken().getSubject())
                .filter(user -> user.employmentStatus != EmploymentStatus.TERMINATED);
    }

    public boolean hasRole(Authentication authentication, AppRole role) {
        return currentUser(authentication).map(user -> user.role == role).orElse(false);
    }

    public boolean hasRole(Authentication authentication, String role) {
        try {
            return hasRole(authentication, AppRole.valueOf(role));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public boolean hasAnyRole(Authentication authentication, AppRole... roles) {
        return currentUser(authentication)
                .map(user -> java.util.Arrays.stream(roles).anyMatch(role -> user.role == role))
                .orElse(false);
    }

    public boolean hasAnyRole(Authentication authentication, String... roles) {
        return currentUser(authentication)
                .map(user -> java.util.Arrays.stream(roles).anyMatch(role -> user.role.name().equals(role)))
                .orElse(false);
    }
}
