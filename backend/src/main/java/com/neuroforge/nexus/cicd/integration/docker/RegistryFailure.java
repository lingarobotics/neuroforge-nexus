package com.neuroforge.nexus.cicd.integration.docker;

final class RegistryFailure extends RuntimeException {
    final String category;
    final int retrySeconds;
    final Integrity integrity;

    enum Stage { TAG_MANIFEST, IMMUTABLE_DIGEST_MANIFEST, CHILD_MANIFEST }

    // Only bounded, non-secret fields cross the verification boundary. Never retain an HTTP response.
    record Integrity(Stage stage, String repository, String reference, String contentType, String returnedDigest,
                     String expectedDigest, String calculatedDigest, String tagMediaType, String reason) {
        Integrity {
            repository = safe(repository, "[a-z0-9._/-]{1,255}");
            reference = safe(reference, "sha256:[0-9a-f]{64}|[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,127}");
            contentType = contentType == null ? null : safe(contentType.split(";", 2)[0].trim(),
                    "[a-zA-Z0-9.+_-]{1,64}/[a-zA-Z0-9.+_-]{1,128}");
            returnedDigest = safe(returnedDigest, "sha256:[0-9a-f]{64}");
            expectedDigest = safe(expectedDigest, "sha256:[0-9a-f]{64}");
        }

        private static String safe(String value, String pattern) {
            return value == null || value.matches(pattern) ? value : "[redacted]";
        }
    }

    RegistryFailure(String category) {
        this(category, 0);
    }

    RegistryFailure(String category, int retrySeconds) {
        super(category);
        this.category = category;
        this.retrySeconds = retrySeconds;
        this.integrity = null;
    }

    RegistryFailure(Integrity integrity, IllegalArgumentException cause) {
        super("INTEGRITY_FAILURE", cause);
        this.category = "INTEGRITY_FAILURE";
        this.retrySeconds = 0;
        this.integrity = integrity;
    }

    static RegistryFailure status(int code, String retry) {
        return switch (code) {
            case 401 -> new RegistryFailure("AUTHENTICATION_REQUIRED");
            case 403 -> new RegistryFailure("ACCESS_DENIED");
            case 404 -> new RegistryFailure("NOT_FOUND");
            case 429 -> new RegistryFailure("RATE_LIMITED",
                    retry != null && retry.matches("[0-9]{1,6}") ? Integer.parseInt(retry) : 60);
            default -> new RegistryFailure("PROVIDER_UNAVAILABLE");
        };
    }
}
