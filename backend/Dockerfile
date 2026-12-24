# Multi-stage Dockerfile for NeuroForge Nexus Spring Boot Backend (Java 25)
FROM maven:3.9.9-eclipse-temurin-25 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN addgroup -S neuroforge && adduser -S neuroforge -G neuroforge
COPY --from=build /app/target/*.jar app.jar
USER neuroforge
EXPOSE 8081
# Do NOT hardcode localhost for DB/Keycloak inside container; inject via env vars (e.g. POSTGRES_HOST=postgres or host.docker.internal)
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
