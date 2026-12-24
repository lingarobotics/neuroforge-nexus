
package com.neuroforge.nexus.cicd.security;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * Encrypts and decrypts external provider credentials and webhook secrets at rest
 * using AES-256-GCM.
 *
 * Credentials are never logged or returned to Angular clients.
 * This service exclusively uses CICD_CREDENTIAL_ENCRYPTION_KEY.
 */
@Service
public class CredentialEncryptionService {

    private static final String VERSION_PREFIX = "v1.";
    private static final String ALGORITHM = "AES/GCM/NoPadding";

    private static final int KEY_LENGTH_BYTES = 32;
    private static final int NONCE_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec keySpec;

    public CredentialEncryptionService(CicdProperties properties) {
        if (properties == null) {
            throw new IllegalStateException(
                    "CI/CD encryption configuration is unavailable");
        }

        this.keySpec = parseKey(properties.getCredentialEncryptionKey());
    }

    private static SecretKeySpec parseKey(String encodedKey) {
        if (encodedKey == null || encodedKey.isBlank()) {
            throw new IllegalStateException(
                    "Missing CICD_CREDENTIAL_ENCRYPTION_KEY; "
                            + "configure a Base64-encoded 32-byte AES key");
        }

        final byte[] keyBytes;

        try {
            keyBytes = Base64.getDecoder().decode(encodedKey.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "CICD_CREDENTIAL_ENCRYPTION_KEY must be valid standard Base64",
                    exception);
        }

        if (keyBytes.length != KEY_LENGTH_BYTES) {
            throw new IllegalStateException(
                    "CICD_CREDENTIAL_ENCRYPTION_KEY must decode to exactly 32 bytes");
        }

        return new SecretKeySpec(keyBytes, "AES");
    }

    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            return null;
        }

        byte[] nonce = new byte[NONCE_LENGTH_BYTES];
        RANDOM.nextBytes(nonce);

        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);

            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    keySpec,
                    new GCMParameterSpec(TAG_LENGTH_BITS, nonce));

            byte[] encrypted = cipher.doFinal(
                    plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] payload = ByteBuffer.allocate(
                            nonce.length + encrypted.length)
                    .put(nonce)
                    .put(encrypted)
                    .array();

            return VERSION_PREFIX
                    + Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(payload);

        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(
                    "Failed to encrypt provider credential",
                    exception);
        }
    }

    public String decrypt(String encryptedValue) {
        if (encryptedValue == null || encryptedValue.isBlank()) {
            return null;
        }

        if (!encryptedValue.startsWith(VERSION_PREFIX)) {
            throw new IllegalStateException(
                    "Unsupported encrypted credential format");
        }

        byte[] payload;

        try {
            payload = Base64.getUrlDecoder().decode(
                    encryptedValue.substring(VERSION_PREFIX.length()));

        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Corrupted encrypted credential payload",
                    exception);
        }

        // Minimum payload: 12-byte nonce + 16-byte authentication tag.
        if (payload.length <= NONCE_LENGTH_BYTES + (TAG_LENGTH_BITS / 8)) {
            throw new IllegalStateException(
                    "Invalid encrypted credential payload length");
        }

        byte[] nonce = new byte[NONCE_LENGTH_BYTES];
        byte[] encrypted = new byte[payload.length - NONCE_LENGTH_BYTES];

        ByteBuffer.wrap(payload)
                .get(nonce)
                .get(encrypted);

        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);

            cipher.init(
                    Cipher.DECRYPT_MODE,
                    keySpec,
                    new GCMParameterSpec(TAG_LENGTH_BITS, nonce));

            byte[] decrypted = cipher.doFinal(encrypted);

            return new String(decrypted, StandardCharsets.UTF_8);

        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(
                    "Failed to decrypt provider credential",
                    exception);
        }
    }
}
