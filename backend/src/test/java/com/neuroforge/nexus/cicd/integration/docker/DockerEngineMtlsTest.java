package com.neuroforge.nexus.cicd.integration.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.neuroforge.nexus.cicd.config.CicdProperties;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.ConnectionType;
import com.neuroforge.nexus.cicd.security.CredentialEncryptionService;
import com.neuroforge.nexus.cicd.security.OutboundConnectionGuard;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Key;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.server.ResponseStatusException;

class DockerEngineMtlsTest {

    private static final String TEST_KEY =
            Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final char[] STORE_PASS = "changeit".toCharArray();

    @TempDir
    static Path tempDir;

    static String caCertPem;
    static String untrustedCaCertPem;
    static String clientCertPem;
    static String clientKeyPem;
    static String otherClientKeyPem;
    static String expiredCertPem;
    static KeyStore serverKeyStore;
    static KeyStore wrongHostServerKeyStore;
    static KeyStore caTrustStore;

    private CredentialEncryptionService encryption;
    private DockerEngineClient client;

    @BeforeAll
    static void generateTestPki() throws Exception {
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();

        Path caP12 = tempDir.resolve("ca.p12");
        Path untrustedCaP12 = tempDir.resolve("untrusted-ca.p12");
        Path serverP12 = tempDir.resolve("server.p12");
        Path wrongHostP12 = tempDir.resolve("wrong-host.p12");
        Path clientP12 = tempDir.resolve("client.p12");
        Path otherClientP12 = tempDir.resolve("other-client.p12");
        Path expiredP12 = tempDir.resolve("expired.p12");

        // 1. Trusted CA & Untrusted CA
        runKeytool(keytool, "-genkeypair", "-alias", "ca", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=TestDockerCA", "-ext", "bc:c=ca:true", "-validity", "30",
                "-keystore", caP12.toString(), "-storetype", "PKCS12", "-storepass", "changeit");
        runKeytool(keytool, "-genkeypair", "-alias", "ca", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=UntrustedCA", "-ext", "bc:c=ca:true", "-validity", "30",
                "-keystore", untrustedCaP12.toString(), "-storetype", "PKCS12", "-storepass", "changeit");

        // 2. Server cert signed by Trusted CA with SAN IP:127.0.0.1
        runKeytool(keytool, "-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=127.0.0.1", "-validity", "30",
                "-keystore", serverP12.toString(), "-storetype", "PKCS12", "-storepass", "changeit");
        Path serverCsr = tempDir.resolve("server.csr");
        Path serverCert = tempDir.resolve("server.crt");
        Path caCertFile = tempDir.resolve("ca.crt");
        runKeytool(keytool, "-exportcert", "-rfc", "-alias", "ca", "-keystore", caP12.toString(),
                "-storepass", "changeit", "-file", caCertFile.toString());
        runKeytool(keytool, "-certreq", "-alias", "server", "-keystore", serverP12.toString(),
                "-storepass", "changeit", "-file", serverCsr.toString());
        runKeytool(keytool, "-gencert", "-alias", "ca", "-keystore", caP12.toString(),
                "-storepass", "changeit", "-infile", serverCsr.toString(), "-outfile", serverCert.toString(),
                "-ext", "SAN=IP:127.0.0.1,DNS:localhost", "-validity", "30", "-rfc");
        runKeytool(keytool, "-importcert", "-noprompt", "-alias", "ca", "-keystore", serverP12.toString(),
                "-storepass", "changeit", "-file", caCertFile.toString());
        runKeytool(keytool, "-importcert", "-noprompt", "-alias", "server", "-keystore", serverP12.toString(),
                "-storepass", "changeit", "-file", serverCert.toString());

        // 3. Wrong-hostname server cert signed by Trusted CA
        runKeytool(keytool, "-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=wrong-host.example", "-validity", "30",
                "-keystore", wrongHostP12.toString(), "-storetype", "PKCS12", "-storepass", "changeit");
        Path wrongCsr = tempDir.resolve("wrong.csr");
        Path wrongCert = tempDir.resolve("wrong.crt");
        runKeytool(keytool, "-certreq", "-alias", "server", "-keystore", wrongHostP12.toString(),
                "-storepass", "changeit", "-file", wrongCsr.toString());
        runKeytool(keytool, "-gencert", "-alias", "ca", "-keystore", caP12.toString(),
                "-storepass", "changeit", "-infile", wrongCsr.toString(), "-outfile", wrongCert.toString(),
                "-ext", "SAN=DNS:wrong-host.example", "-validity", "30", "-rfc");
        runKeytool(keytool, "-importcert", "-noprompt", "-alias", "ca", "-keystore", wrongHostP12.toString(),
                "-storepass", "changeit", "-file", caCertFile.toString());
        runKeytool(keytool, "-importcert", "-noprompt", "-alias", "server", "-keystore", wrongHostP12.toString(),
                "-storepass", "changeit", "-file", wrongCert.toString());

        // 4. Client cert signed by Trusted CA + a second unrelated keypair
        runKeytool(keytool, "-genkeypair", "-alias", "client", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=nexus-client", "-validity", "30",
                "-keystore", clientP12.toString(), "-storetype", "PKCS12", "-storepass", "changeit");
        Path clientCsr = tempDir.resolve("client.csr");
        Path clientCert = tempDir.resolve("client.crt");
        runKeytool(keytool, "-certreq", "-alias", "client", "-keystore", clientP12.toString(),
                "-storepass", "changeit", "-file", clientCsr.toString());
        runKeytool(keytool, "-gencert", "-alias", "ca", "-keystore", caP12.toString(),
                "-storepass", "changeit", "-infile", clientCsr.toString(), "-outfile", clientCert.toString(),
                "-validity", "30", "-rfc");
        runKeytool(keytool, "-importcert", "-noprompt", "-alias", "ca", "-keystore", clientP12.toString(),
                "-storepass", "changeit", "-file", caCertFile.toString());
        runKeytool(keytool, "-importcert", "-noprompt", "-alias", "client", "-keystore", clientP12.toString(),
                "-storepass", "changeit", "-file", clientCert.toString());

        runKeytool(keytool, "-genkeypair", "-alias", "client", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=other-client", "-validity", "30",
                "-keystore", otherClientP12.toString(), "-storetype", "PKCS12", "-storepass", "changeit");

        // 5. Expired cert
        runKeytool(keytool, "-genkeypair", "-alias", "expired", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=expired", "-startdate", "-10d", "-validity", "1",
                "-keystore", expiredP12.toString(), "-storetype", "PKCS12", "-storepass", "changeit");

        caCertPem = Files.readString(caCertFile, StandardCharsets.UTF_8);
        Path untrustedCaCertFile = tempDir.resolve("untrusted-ca.crt");
        runKeytool(keytool, "-exportcert", "-rfc", "-alias", "ca", "-keystore", untrustedCaP12.toString(),
                "-storepass", "changeit", "-file", untrustedCaCertFile.toString());
        untrustedCaCertPem = Files.readString(untrustedCaCertFile, StandardCharsets.UTF_8);

        clientCertPem = Files.readString(clientCert, StandardCharsets.UTF_8);
        clientKeyPem = extractPrivateKeyPem(clientP12, "client");
        otherClientKeyPem = extractPrivateKeyPem(otherClientP12, "client");
        expiredCertPem = extractCertPem(expiredP12, "expired");

        serverKeyStore = loadKeyStore(serverP12);
        wrongHostServerKeyStore = loadKeyStore(wrongHostP12);
        caTrustStore = KeyStore.getInstance("PKCS12");
        caTrustStore.load(null, null);
        KeyStore caKs = loadKeyStore(caP12);
        caTrustStore.setCertificateEntry("ca", caKs.getCertificate("ca"));
    }

    private void initClient() {
        CicdProperties props = new CicdProperties();
        props.setCredentialEncryptionKey(TEST_KEY);
        encryption = new CredentialEncryptionService(props);
        OutboundConnectionGuard guard = new OutboundConnectionGuard(props);
        client = new DockerEngineClient(guard, encryption, new DockerEngineTlsMaterialBuilder());
    }

    @Test
    void mutualTlsHandshakeSucceedsWithValidCaAndClientKeypair() throws Exception {
        initClient();
        HttpsServer server = startMtlsServer(serverKeyStore, caTrustStore);
        try {
            DockerEngineConnection conn = buildConn("https://127.0.0.1:" + server.getAddress().getPort(), true);
            Map<String, Object> version = client.getVersion(conn);
            assertEquals("27.0.0", version.get("Version"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void untrustedServerCaFailsHandshake() throws Exception {
        initClient();
        HttpsServer server = startMtlsServer(serverKeyStore, caTrustStore);
        try {
            DockerEngineConnection conn = new DockerEngineConnection();
            conn.endpointUrl = "https://127.0.0.1:" + server.getAddress().getPort();
            conn.connectionType = ConnectionType.REMOTE_TLS;
            conn.tlsEnabled = true;
            conn.hostApproved = true;
            conn.encryptedCaCert = encryption.encrypt(untrustedCaCertPem);
            conn.encryptedClientCert = encryption.encrypt(clientCertPem);
            conn.encryptedClientKey = encryption.encrypt(clientKeyPem);

            assertThrows(ResourceAccessException.class, () -> client.getVersion(conn));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void hostnameVerificationRejectsMismatchedServerSan() throws Exception {
        initClient();
        HttpsServer server = startMtlsServer(wrongHostServerKeyStore, caTrustStore);
        try {
            DockerEngineConnection conn = buildConn("https://127.0.0.1:" + server.getAddress().getPort(), true);
            assertThrows(ResourceAccessException.class, () -> client.getVersion(conn));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void invalidAndMalformedPemRejectedWithoutLeakingKey() {
        initClient();
        DockerEngineConnection conn = buildConn("https://127.0.0.1:2376", true);
        conn.encryptedCaCert = encryption.encrypt("NOT A VALID PEM");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> client.getVersion(conn));
        assertEquals(400, ex.getStatusCode().value());
        assertFalse(ex.getMessage().contains(clientKeyPem));
    }

    @Test
    void pemMarkerAndBodyFailuresAreRejected() {
        DockerEngineTlsMaterialBuilder builder = new DockerEngineTlsMaterialBuilder();
        for (String pem : List.of(
                "-----BEGIN CERTIFICATE-----\n" + "\n".repeat(50_000),
                "-----BEGIN CERTIFICATE-----\n!\n-----END CERTIFICATE-----",
                "-----BEGIN CERTIFICATE-----\n  \n-----END CERTIFICATE-----",
                "-----BEGIN CERTIFICATE-----\nZm9v\n-----END CERTIFICATE-----",
                " ",
                "x".repeat(1_000_001))) {
            assertEquals(400, assertThrows(ResponseStatusException.class,
                    () -> builder.buildTrustOnlyContext(pem)).getStatusCode().value());
        }
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> builder.buildTrustOnlyContext(null)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> builder.buildTrustOnlyContext("")).getStatusCode().value());
    }

    @Test
    void privateKeyFooterAndBodyFailuresAreRejected() {
        DockerEngineTlsMaterialBuilder builder = new DockerEngineTlsMaterialBuilder();
        for (String key : List.of(
                "-----BEGIN PRIVATE KEY-----\n" + "\n".repeat(50_000),
                "-----BEGIN PRIVATE KEY-----\n!\n-----END PRIVATE KEY-----",
                "-----BEGIN PRIVATE KEY-----\n  \n-----END PRIVATE KEY-----")) {
            assertEquals(400, assertThrows(ResponseStatusException.class,
                    () -> builder.buildMutualTlsContext(caCertPem, clientCertPem, key)).getStatusCode().value());
        }
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> builder.buildMutualTlsContext(caCertPem, clientCertPem, null)).getStatusCode().value());
    }

    @Test
    void multiCertificateCaBundleAndClientKeyRemainSupported() {
        DockerEngineTlsMaterialBuilder builder = new DockerEngineTlsMaterialBuilder();
        assertNotNull(builder.buildTrustOnlyContext(caCertPem + untrustedCaCertPem));
        assertNotNull(builder.buildMutualTlsContext(caCertPem, clientCertPem, clientKeyPem));
    }

    @Test
    void ecAndEd25519Pkcs8KeysRemainSupported() throws Exception {
        DockerEngineTlsMaterialBuilder builder = new DockerEngineTlsMaterialBuilder();
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        for (String algorithm : List.of("EC", "Ed25519")) {
            Path store = tempDir.resolve("client-" + algorithm + ".p12");
            runKeytool(keytool, "-genkeypair", "-alias", "client", "-keyalg", algorithm,
                    "-dname", "CN=test-" + algorithm, "-validity", "30",
                    "-keystore", store.toString(), "-storetype", "PKCS12", "-storepass", "changeit");
            String certificate = extractCertPem(store, "client");
            String key = extractPrivateKeyPem(store, "client");
            assertNotNull(builder.buildMutualTlsContext(caCertPem, certificate, key));
        }
    }

    @Test
    void expiredCertificateRejected() {
        initClient();
        DockerEngineConnection conn = buildConn("https://127.0.0.1:2376", true);
        conn.encryptedCaCert = encryption.encrypt(expiredCertPem);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> client.getVersion(conn));
        assertEquals(400, ex.getStatusCode().value());
    }

    @Test
    void mismatchedClientCertAndPrivateKeyRejected() {
        initClient();
        DockerEngineConnection conn = buildConn("https://127.0.0.1:2376", true);
        conn.encryptedClientKey = encryption.encrypt(otherClientKeyPem);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> client.getVersion(conn));
        assertEquals(400, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("does not match"));
        assertFalse(ex.getMessage().contains("BEGIN PRIVATE KEY"));
    }

    @Test
    void missingClientCertOrPrivateKeyRejectedWithNoFallback() {
        initClient();
        DockerEngineConnection missingCert = buildConn("https://127.0.0.1:2376", true);
        missingCert.encryptedClientCert = null;
        assertThrows(ResponseStatusException.class, () -> client.getVersion(missingCert));

        DockerEngineConnection missingKey = buildConn("https://127.0.0.1:2376", true);
        missingKey.encryptedClientKey = null;
        assertThrows(ResponseStatusException.class, () -> client.getVersion(missingKey));

        DockerEngineConnection httpWithMtls = buildConn("http://127.0.0.1:2375", true);
        assertThrows(ResponseStatusException.class, () -> client.getVersion(httpWithMtls));
    }

    @Test
    void corruptedEncryptedCredentialFailsSafely() {
        initClient();
        DockerEngineConnection conn = buildConn("https://127.0.0.1:2376", true);
        conn.encryptedClientKey = "v1.corrupted-base64-payload";
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> client.getVersion(conn));
        assertEquals(500, ex.getStatusCode().value());
        assertFalse(ex.getMessage().contains("corrupted-base64-payload"));
    }

    @Test
    void nonMtlsLocalTcpConnectionRemainsCompatible() throws Exception {
        initClient();
        HttpServer plainServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        plainServer.createContext("/version", exchange -> {
            byte[] body = "{\"Version\":\"27.0.0\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        plainServer.start();
        try {
            DockerEngineConnection conn = new DockerEngineConnection();
            conn.endpointUrl = "http://127.0.0.1:" + plainServer.getAddress().getPort();
            conn.connectionType = ConnectionType.LOCAL_TCP;
            conn.tlsEnabled = false;
            conn.hostApproved = true;
            Map<String, Object> version = client.getVersion(conn);
            assertEquals("27.0.0", version.get("Version"));
        } finally {
            plainServer.stop(0);
        }
    }

    @Test
    void ssrfValidationRemainsEnforcedForDockerEngine() {
        initClient();
        DockerEngineConnection unapproved = buildConn("https://127.0.0.1:2376", false);
        ResponseStatusException ex1 = assertThrows(ResponseStatusException.class, () -> client.getVersion(unapproved));
        assertEquals(403, ex1.getStatusCode().value());

        DockerEngineConnection metadata = buildConn("https://169.254.169.254/latest/meta-data", true);
        ResponseStatusException ex2 = assertThrows(ResponseStatusException.class, () -> client.getVersion(metadata));
        assertEquals(403, ex2.getStatusCode().value());
    }

    private DockerEngineConnection buildConn(String url, boolean hostApproved) {
        DockerEngineConnection conn = new DockerEngineConnection();
        conn.endpointUrl = url;
        conn.connectionType = ConnectionType.REMOTE_TLS;
        conn.tlsEnabled = true;
        conn.hostApproved = hostApproved;
        conn.encryptedCaCert = encryption.encrypt(caCertPem);
        conn.encryptedClientCert = encryption.encrypt(clientCertPem);
        conn.encryptedClientKey = encryption.encrypt(clientKeyPem);
        return conn;
    }

    private static HttpsServer startMtlsServer(KeyStore serverKs, KeyStore clientTrustKs) throws Exception {
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(serverKs, STORE_PASS);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(clientTrustKs);
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(kmf.getKeyManagers(), tmf.getTrustManagers(), new SecureRandom());

        HttpsServer server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(ssl) {
            @Override
            public void configure(HttpsParameters params) {
                SSLParameters sslParams = getSSLContext().getDefaultSSLParameters();
                sslParams.setNeedClientAuth(true);
                params.setSSLParameters(sslParams);
            }
        });
        server.createContext("/version", exchange -> {
            assertNotNull(((com.sun.net.httpserver.HttpsExchange) exchange).getSSLSession().getPeerCertificates());
            byte[] body = "{\"Version\":\"27.0.0\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        server.start();
        return server;
    }

    private static KeyStore loadKeyStore(Path path) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(path)) {
            ks.load(in, STORE_PASS);
        }
        return ks;
    }

    private static String extractPrivateKeyPem(Path p12Path, String alias) throws Exception {
        KeyStore ks = loadKeyStore(p12Path);
        Key key = ks.getKey(alias, STORE_PASS);
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8))
                .encodeToString(key.getEncoded());
        return "-----BEGIN PRIVATE KEY-----\n" + b64 + "\n-----END PRIVATE KEY-----\n";
    }

    private static String extractCertPem(Path p12Path, String alias) throws Exception {
        KeyStore ks = loadKeyStore(p12Path);
        Certificate cert = ks.getCertificate(alias);
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8))
                .encodeToString(cert.getEncoded());
        return "-----BEGIN CERTIFICATE-----\n" + b64 + "\n-----END CERTIFICATE-----\n";
    }

    private static void runKeytool(String... args) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(List.of(args));
        pb.redirectErrorStream(true);
        Process p = pb.start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.getInputStream().transferTo(out);
        int exit = p.waitFor();
        if (exit != 0) {
            throw new IllegalStateException("keytool failed (" + exit + "): " + out.toString(StandardCharsets.UTF_8));
        }
    }
}
