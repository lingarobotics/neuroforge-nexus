package com.neuroforge.nexus.cicd.integration.docker;

import java.io.ByteArrayInputStream;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateFactory;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Parses and validates PEM-encoded X.509 certificates and PKCS#8 private keys,
 * constructing connection-isolated SSLContext instances for Docker Engine mTLS.
 * Never logs or exposes private key material.
 */
@Component
public class DockerEngineTlsMaterialBuilder {
    private static final String BEGIN_CERT = "-----BEGIN CERTIFICATE-----";
    private static final String END_CERT = "-----END CERTIFICATE-----";
    private static final String BEGIN_KEY = "-----BEGIN PRIVATE KEY-----";
    private static final String END_KEY = "-----END PRIVATE KEY-----";
    private static final int MAX_PEM_CHARS = 1_000_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    public SSLContext buildMutualTlsContext(String caCertPem, String clientCertPem, String clientKeyPem) {
        if (caCertPem == null || caCertPem.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CA certificate is required for mTLS");
        }
        if (clientCertPem == null || clientCertPem.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Client certificate is required for mTLS");
        }
        if (clientKeyPem == null || clientKeyPem.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Client private key is required for mTLS");
        }

        List<X509Certificate> caCerts = parseCertificates(caCertPem, "CA certificate");
        List<X509Certificate> clientCerts = parseCertificates(clientCertPem, "client certificate");
        PrivateKey privateKey = parsePrivateKey(clientKeyPem);

        X509Certificate leafClientCert = clientCerts.get(0);
        verifyKeyPairMatch(leafClientCert.getPublicKey(), privateKey);

        try {
            TrustManagerFactory tmf = buildTrustManagerFactory(caCerts);
            KeyManagerFactory kmf = buildKeyManagerFactory(clientCerts, privateKey);
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(kmf.getKeyManagers(), tmf.getTrustManagers(), RANDOM);
            return sslContext;
        } catch (GeneralSecurityException ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Failed to initialize mutual TLS context");
        }
    }

    public SSLContext buildTrustOnlyContext(String caCertPem) {
        if (caCertPem == null || caCertPem.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CA certificate is required");
        }
        List<X509Certificate> caCerts = parseCertificates(caCertPem, "CA certificate");
        try {
            TrustManagerFactory tmf = buildTrustManagerFactory(caCerts);
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, tmf.getTrustManagers(), RANDOM);
            return sslContext;
        } catch (GeneralSecurityException ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Failed to initialize TLS trust context");
        }
    }

    private List<X509Certificate> parseCertificates(String pem, String label) {
        List<X509Certificate> certs = new ArrayList<>();
        requireBounded(pem);
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            int offset = 0;
            int begin;
            while ((begin = pem.indexOf(BEGIN_CERT, offset)) >= 0) {
                int bodyStart = begin + BEGIN_CERT.length();
                int end = pem.indexOf(END_CERT, bodyStart);
                if (end < 0) {
                    throw new IllegalArgumentException("Missing certificate footer");
                }
                byte[] der = decodeBody(pem, bodyStart, end);
                X509Certificate cert = (X509Certificate) factory.generateCertificate(new ByteArrayInputStream(der));
                cert.checkValidity();
                certs.add(cert);
                offset = end + END_CERT.length();
            }
        } catch (CertificateExpiredException | CertificateNotYetValidException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + label + ": certificate expired or not yet valid");
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed " + label + " PEM");
        }
        if (certs.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No valid PEM certificate found in " + label);
        }
        return certs;
    }

    private PrivateKey parsePrivateKey(String pem) {
        requireBounded(pem);
        int begin = pem.indexOf(BEGIN_KEY);
        if (begin < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Client private key must be an unencrypted PKCS#8 PEM (BEGIN PRIVATE KEY)");
        }
        byte[] der;
        try {
            int bodyStart = begin + BEGIN_KEY.length();
            int end = pem.indexOf(END_KEY, bodyStart);
            if (end < 0) {
                throw new IllegalArgumentException("Missing private key footer");
            }
            der = decodeBody(pem, bodyStart, end);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed client private key PEM");
        }

        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(der);
        for (String alg : List.of("RSA", "EC", "Ed25519", "EdDSA")) {
            try {
                return KeyFactory.getInstance(alg).generatePrivate(spec);
            } catch (GeneralSecurityException ignored) {
                // Try next supported key algorithm
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported or malformed client private key");
    }

    private static void requireBounded(String pem) {
        if (pem.length() > MAX_PEM_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PEM input is too large");
        }
    }

    private static byte[] decodeBody(String pem, int start, int end) {
        StringBuilder base64 = new StringBuilder(end - start);
        for (int i = start; i < end; i++) {
            char c = pem.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == '\u000b') {
                continue;
            }
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '+' || c == '/' || c == '=') {
                base64.append(c);
            } else {
                throw new IllegalArgumentException("Invalid PEM body character");
            }
        }
        if (base64.isEmpty()) {
            throw new IllegalArgumentException("Empty PEM body");
        }
        return Base64.getDecoder().decode(base64.toString());
    }

    private void verifyKeyPairMatch(PublicKey publicKey, PrivateKey privateKey) {
        String sigAlg = switch (privateKey.getAlgorithm().toUpperCase()) {
            case "RSA" -> "SHA256withRSA";
            case "EC" -> "SHA256withECDSA";
            case "ED25519", "EDDSA" -> "Ed25519";
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported client key algorithm");
        };
        try {
            byte[] challenge = new byte[32];
            RANDOM.nextBytes(challenge);
            Signature signer = Signature.getInstance(sigAlg);
            signer.initSign(privateKey, RANDOM);
            signer.update(challenge);
            byte[] sig = signer.sign();

            Signature verifier = Signature.getInstance(sigAlg);
            verifier.initVerify(publicKey);
            verifier.update(challenge);
            if (!verifier.verify(sig)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Client private key does not match client certificate");
            }
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (GeneralSecurityException ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Client private key does not match client certificate");
        }
    }

    private TrustManagerFactory buildTrustManagerFactory(List<X509Certificate> caCerts)
            throws GeneralSecurityException {
        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        try {
            trustStore.load(null, null);
        } catch (java.io.IOException ex) {
            throw new GeneralSecurityException("Failed to initialize trust store", ex);
        }
        for (int i = 0; i < caCerts.size(); i++) {
            trustStore.setCertificateEntry("ca-" + i, caCerts.get(i));
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trustStore);
        return tmf;
    }

    private KeyManagerFactory buildKeyManagerFactory(List<X509Certificate> clientCerts, PrivateKey privateKey)
            throws GeneralSecurityException {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        char[] ephemeralPassword = generateEphemeralPassword();
        try {
            keyStore.load(null, null);
        } catch (java.io.IOException ex) {
            throw new GeneralSecurityException("Failed to initialize key store", ex);
        }
        keyStore.setKeyEntry("docker-client", privateKey, ephemeralPassword, clientCerts.toArray(Certificate[]::new));
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, ephemeralPassword);
        return kmf;
    }

    private static char[] generateEphemeralPassword() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes).toCharArray();
    }
}
