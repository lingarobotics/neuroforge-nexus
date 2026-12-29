package com.neuroforge.nexus.cicd;

import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;

@EnabledIfSystemProperty(named = "m3.postgres", matches = "true")
@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=jdbc:tc:postgresql:16-alpine:///m3validation",
        "spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver",
        "spring.datasource.username=test", "spring.datasource.password=test",
        "spring.flyway.enabled=true", "spring.flyway.schemas=neuroforge",
        "spring.flyway.default-schema=neuroforge",
        "spring.jpa.properties.hibernate.default_schema=neuroforge",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class EvidenceSchemaTest {
    @Test void migratedSchemaSupportsEvidenceQueries(@Autowired CicdBuildAttemptRepository attempts) {
        org.junit.jupiter.api.Assertions.assertTrue(attempts.pendingEvidence().isEmpty());
        org.junit.jupiter.api.Assertions.assertTrue(attempts.lockEvidence(1L).isEmpty());
    }
}
