package com.neuroforge.nexus.cicd.service;

import static org.junit.jupiter.api.Assertions.*;
import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.*;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ExecutionProvider;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class ExecutionEvidenceTest {
    @Test void dockerScannerIdentityIsScopedToTheConfiguredJenkinsProjectAndConnection() {
        var properties = new CicdProperties();
        properties.setSonarAccounts(Map.of(8L, new CicdProperties.SonarAccount(
                "http://localhost:9000", "fixture", "app", "http://nexus-sonarqube:9000")));
        var mapper = new ObjectMapper();
        var evidence = new ExecutionEvidence(null, null, null, mapper, properties);
        var a = new CicdBuildAttempt();
        a.executionProvider = ExecutionProvider.JENKINS;
        a.correlationUuid = UUID.randomUUID().toString();
        a.build = new CicdBuild();
        a.build.commitSha = "a".repeat(40);
        a.jenkinsBuildNumber = 6;
        var context = Map.<String, Object>of("repository", "owner/app", "key", "app",
                "server", "http://localhost:9000", "sonarConnection", "8", "job", "NeuroForge-Code-Analysis");
        var doc = mapper.createObjectNode().put("provider", "JENKINS").put("repository", "owner/app")
                .put("revision", a.build.commitSha).put("execution", "6").put("attempt", "1")
                .put("correlation", a.correlationUuid).put("task", "ce-42").put("key", "app")
                .put("server", "http://nexus-sonarqube:9000");
        a.evidenceContext = context;
        evidence.validate(a, "sonar", doc);
        assertThrows(IllegalArgumentException.class, () ->
                evidence.validate(a, "sonar", doc.deepCopy().put("server", "http://other:9000")));
        for (String field : new String[]{"server", "sonarConnection", "job", "key"}) {
            a.evidenceContext = new java.util.HashMap<>(context);
            a.evidenceContext.put(field, "9");
            var claim = doc.deepCopy().put("key", a.evidenceContext.get("key").toString());
            assertThrows(IllegalArgumentException.class, () -> evidence.validate(a, "sonar", claim), field);
        }
    }

    @Test void rejectCrossRunCrossProviderAndCrossProjectClaims() {
        var mapper = new ObjectMapper();
        var evidence = new ExecutionEvidence(null, null, null, mapper, new CicdProperties());
        var a = new CicdBuildAttempt();
        a.correlationUuid = UUID.randomUUID().toString();
        a.build = new CicdBuild();
        a.build.commitSha = "a".repeat(40);
        a.evidenceContext = Map.of("repository", "owner/app", "key", "app",
                "server", "https://sonar.test", "image", "registry.test/owner/app");
        a.githubRunId = 123L;
        a.githubRunAttempt = 2;
        a.jenkinsBuildNumber = 23;
        for (var provider : ExecutionProvider.values()) {
            a.executionProvider = provider;
            boolean github = provider == ExecutionProvider.GITHUB_ACTIONS;
            var common = mapper.createObjectNode().put("provider", provider.name())
                    .put("repository", "owner/app").put("revision", a.build.commitSha)
                    .put("execution", github ? "123" : "23").put("attempt", github ? "2" : "1")
                    .put("correlation", a.correlationUuid);
            for (String kind : new String[]{"sonar", "oci"}) {
                var doc = common.deepCopy();
                if (kind.equals("sonar")) {
                    doc.put("task", "ce-42").put("key", "app").put("server", "https://sonar.test");
                } else {
                    doc.put("digest", "sha256:" + "a".repeat(64)).put("image", "registry.test/owner/app")
                            .put("outcome", "PUBLISHED");
                }
                evidence.validate(a, kind, doc);
                for (var field : doc.propertyNames()) {
                    var bad = doc.deepCopy().put(field, "wrong/value");
                    assertThrows(IllegalArgumentException.class, () -> evidence.validate(a, kind, bad), field);
                }
            }
        }
    }
}
