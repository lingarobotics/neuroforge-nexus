package com.neuroforge.nexus.cicd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.integration.docker.ContainerArtifactService;
import com.neuroforge.nexus.cicd.security.CredentialEncryptionService;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.neuroforge.nexus.cicd.service.WebhookProcessingService;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class CicdSecurityAndGuardTest {

    private static final String TEST_KEY =
            Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    @Test
    void credentialEncryptionRoundTripAndTamperDetection() {
        CicdProperties props = new CicdProperties();
        props.setCredentialEncryptionKey(TEST_KEY);
        CredentialEncryptionService service = new CredentialEncryptionService(props);

        String encrypted = service.encrypt("super-secret-jenkins-token");
        assertNotEquals("super-secret-jenkins-token", encrypted);
        assertEquals("super-secret-jenkins-token", service.decrypt(encrypted));

        assertThrows(IllegalStateException.class, () -> service.decrypt(encrypted + "tamper"));
    }

    @Test
    void outboundGuardBlocksSsrfAndUnapprovedPrivateHosts() {
        OutboundConnectionGuard guard = new OutboundConnectionGuard(new CicdProperties());

        assertThrows(ResponseStatusException.class,
                () -> guard.validateDestination("http://169.254.169.254/latest/meta-data", true));
        assertThrows(ResponseStatusException.class,
                () -> guard.validateDestination("http://localhost:8080", false));
        assertThrows(ResponseStatusException.class,
                () -> guard.validateDestination("https://user:pass@jenkins.internal", true));
        assertThrows(ResponseStatusException.class,
                () -> guard.validateDestination("http://jenkins.example.com", false));

        assertEquals("http://localhost:8080",
                guard.validateDestination("http://localhost:8080", true).toString());
    }

    @Test
    void webhookHmacSha256Verification() throws Exception {
        String secret = "whsec_test_secret";
        String body = "{\"action\":\"completed\"}";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String hex = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));

        assertTrue(WebhookProcessingService.verifyHmacSha256(secret, body, "sha256=" + hex, "sha256="));
        assertFalse(WebhookProcessingService.verifyHmacSha256(secret, body, "sha256=deadbeef", "sha256="));
        assertFalse(WebhookProcessingService.verifyHmacSha256(secret, body, hex, "sha256="));
    }

    @Test
    void containerDigestValidationRejectsMutableTags() {
        assertThrows(ResponseStatusException.class, () -> ContainerArtifactService.validateImmutableDigest("latest"));
        assertThrows(ResponseStatusException.class, () -> ContainerArtifactService.validateImmutableDigest("v1.0.0"));
        String valid = "sha256:" + "a".repeat(64);
        assertEquals(valid, ContainerArtifactService.validateImmutableDigest(valid));
        for (var invalid : java.util.List.of("sha256:abcdef1234567890", valid + "0", valid + " ",
                valid.toUpperCase(), "sha256:" + "g".repeat(64))) {
            assertThrows(ResponseStatusException.class, () -> ContainerArtifactService.validateImmutableDigest(invalid));
        }
    }
}
