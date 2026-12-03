package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class AdminTransferTokenCipherTest {
    private final AdminTransferTokenCipher cipher =
            new AdminTransferTokenCipher(Base64.getEncoder().encodeToString(new byte[32]));

    @Test
    void encryptsAndAuthenticatesInvitationUrl() {
        String invitationUrl = "https://nexus.example/register-admin?transferToken=secret-token";

        String encrypted = cipher.encrypt(invitationUrl);

        assertFalse(encrypted.contains("secret-token"));
        assertEquals(invitationUrl, cipher.decrypt(encrypted));
        byte[] payload = Base64.getUrlDecoder().decode(encrypted.substring(3));
        payload[payload.length - 1] ^= 0x01;
        String tampered = "v1." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload);
        assertThrows(IllegalStateException.class,
                () -> cipher.decrypt(tampered));
    }

    @Test
    void rejectsKeysThatAreNotThirtyTwoBytes() {
        assertThrows(IllegalStateException.class,
                () -> new AdminTransferTokenCipher(Base64.getEncoder().encodeToString(new byte[16])));
    }
}
