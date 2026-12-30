package com.neuroforge.nexus.cicd.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Additive security filter chain for inbound CI/CD provider webhooks.
 * Webhook endpoints authenticate requests via provider-specific HMAC signatures
 * or shared secrets rather than Keycloak user JWTs.
 */
@Configuration
public class CicdWebhookSecurityConfig {

    @Bean
    @Order(1)
    SecurityFilterChain cicdWebhookSecurityFilterChain(HttpSecurity http) throws Exception {
        return http
                .securityMatcher("/api/v1/cicd/webhooks/**")
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.POST, "/api/v1/cicd/webhooks/**").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/api/v1/cicd/webhooks/**").permitAll()
                        .anyRequest().denyAll())
                .build();
    }
}
