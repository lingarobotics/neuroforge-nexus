package com.neuroforge.keycloak.brevo;

import org.keycloak.email.EmailSenderProvider;
import org.keycloak.email.EmailSenderProviderFactory;
import org.keycloak.Config;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;

public final class BrevoEmailSenderProviderFactory implements EmailSenderProviderFactory {
    public static final String PROVIDER_ID = "brevo";

    @Override
    public EmailSenderProvider create(KeycloakSession session) {
        return new BrevoEmailSenderProvider(
                System.getenv("BREVO_API_KEY"),
                System.getenv("BREVO_SENDER_EMAIL"),
                System.getenv("BREVO_SENDER_NAME"));
    }

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public void init(Config.Scope config) {
    }

    @Override
    public void postInit(KeycloakSessionFactory factory) {
    }

    @Override
    public void close() {
    }
}
