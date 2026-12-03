FROM maven:3.9-eclipse-temurin-21 AS provider-build

WORKDIR /workspace
COPY keycloak/email-sender-brevo/pom.xml pom.xml
COPY keycloak/email-sender-brevo/src src
RUN mvn -B -DskipTests package

FROM quay.io/keycloak/keycloak:26.0.7

COPY --from=provider-build /workspace/target/*.jar /opt/keycloak/providers/
ARG KC_SPI_EMAIL_SENDER_PROVIDER_DEFAULT=brevo
ENV KC_SPI_EMAIL_SENDER_PROVIDER_DEFAULT=${KC_SPI_EMAIL_SENDER_PROVIDER_DEFAULT}
RUN /opt/keycloak/bin/kc.sh build
