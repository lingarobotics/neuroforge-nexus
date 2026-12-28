Analyzed DockerEngineTlsMaterialBuilder.java:L1-200
Analyzed DockerEngineMtlsTest.java:L1-200
Ran find call sites of DockerEngineTlsMaterialBuilder
Ran query SonarQube issues for DockerEngineTlsMaterialBuilder

### Read-Only Investigation: SonarQube Regex Findings (`java:S8786`)

---

#### A. Exact Source Code & Regex Expressions

In [DockerEngineTlsMaterialBuilder.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerEngineTlsMaterialBuilder.java#L37-L40):

- **Line 37 (`CERT_PATTERN`):**
  ```java
  private static final Pattern CERT_PATTERN = Pattern.compile(
          "-----BEGIN CERTIFICATE-----\\s*([A-Za-z0-9+/=\\r\\n]+?)\\s*-----END CERTIFICATE-----");
  ```
- **Line 39 (`PKCS8_KEY_PATTERN`):**
  ```java
  private static final Pattern PKCS8_KEY_PATTERN = Pattern.compile(
          "-----BEGIN PRIVATE KEY-----\\s*([A-Za-z0-9+/=\\r\\n]+?)\\s*-----END PRIVATE KEY-----");
  ```

Each regex extracts the Base64 body between PEM header/footer markers; `parseCertificates` (line 97) and `parsePrivateKey` (line 125) then strip whitespace (`replaceAll("\\s+", "")`) and Base64-decode it.

---

#### B. SonarQube Rule ID

- **Rule ID:** `java:S8786` (verified via `/api/issues/search`)
- **Message:** `"Simplify this regular expression to reduce its runtime, as it has super-linear performance due to backtracking."`

---

#### C. Root Cause of Each Finding

Both patterns have overlapping character classes between adjacent quantifiers:
- `\s*` matches `\r`, `\n`, spaces, and tabs.
- `([A-Za-z0-9+/=\r\n]+?)` **also** matches `\r` and `\n`.
- Trailing `\s*` **also** matches `\r` and `\n`.

When the closing `-----END CERTIFICATE-----` or `-----END PRIVATE KEY-----` marker is missing, the regex engine backtracks across all combinations of `\r`/`\n` between the leading `\s*`, the inner group, and the trailing `\s*`, causing $O(N^2)$ / super-linear runtime.

---

#### D. Input Trust Boundary & Call-Site Analysis

- **Callers:** `DockerEngineClient` ([DockerEngineClient.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerEngineClient.java#L26-L31)) invokes `buildMutualTlsContext(caCertPem, clientCertPem, clientKeyPem)` and `buildTrustOnlyContext(caCertPem)` using decrypted PEM strings from `DockerEngineConnection`.
- **Trust boundary:** **Untrusted.** The PEM strings originate from user-supplied configuration in the Docker Engine connection API.

---

#### E. Security & Performance Implications

- **ReDoS (Denial of Service):** A malformed PEM string containing `-----BEGIN CERTIFICATE-----` (or `-----BEGIN PRIVATE KEY-----`) followed by thousands of newlines/Base64 characters and no `-----END ...-----` footer triggers super-linear backtracking, stalling the request thread.

---

#### F. Recommended Replacement Approach

**Option 1 (Recommended — Zero-backtracking `indexOf` extraction):**  
Replace regex matching in `parseCertificates` and `parsePrivateKey` with linear $O(N)$ `String.indexOf("-----BEGIN ...-----")` / `String.indexOf("-----END ...-----")` scanning, then strip whitespace and Base64-decode. This eliminates regex backtracking entirely.

**Option 2 (Possessive quantifiers in regex):**  
If keeping `Pattern`, use possessive quantifiers on the outer whitespace (`\s*+`) and remove `\r\n` overlap from the trailing `\s*+`:
```java
"-----BEGIN CERTIFICATE-----\\s*+([A-Za-z0-9+/=\\r\\n]+?)\\s*+-----END CERTIFICATE-----"
```
*(Note: `indexOf` scanning is still strictly safer and easier to reason about.)*

---

#### G. Required Regression Tests

In [DockerEngineMtlsTest.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/test/java/com/neuroforge/nexus/cicd/integration/docker/DockerEngineMtlsTest.java):
- **Currently covered:** Valid CA + client keypair (`mutualTlsHandshakeSucceedsWithValidCaAndClientKeypair`), untrusted CA, expired cert, wrong hostname, mismatched keypair.
- **Missing (needed):**
  1. Malformed PEM (invalid Base64, missing `END` footer).
  2. Empty / blank / null input.
  3. Oversized input.
  4. Adversarial backtracking input (`-----BEGIN CERTIFICATE-----` + 50,000 `\n` characters + no `END` marker, asserting fast failure).
  5. Multi-cert CA bundle and RSA/EC/Ed25519/EdDSA PKCS#8 private keys.

---

#### H. Expected Behaviour Differences

None for valid inputs:
- Valid PEM certificates (single or chained) and valid unencrypted PKCS#8 private keys (RSA, EC, Ed25519, EdDSA) remain supported.
- Malformed PEM, expired/not-yet-valid certs, and mismatched keypairs are still rejected with `400 BAD_REQUEST`.

---

#### I. Genuine Finding vs. False Positive

- **Both findings are genuine** (`java:S8786` on lines 37 and 39) due to overlapping `\s*` and `\r\n` quantifiers operating on untrusted PEM input.