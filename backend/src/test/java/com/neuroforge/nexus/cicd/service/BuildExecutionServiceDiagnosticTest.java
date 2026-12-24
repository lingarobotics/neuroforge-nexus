package com.neuroforge.nexus.cicd.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class BuildExecutionServiceDiagnosticTest {

    @Test
    void extractsGitHubValidationMessageAndErrors() {
        String response = """
                {"message":"Invalid workflow dispatch inputs","errors":[{"resource":"Workflow","code":"unprocessable","value":"sensitive value omitted"}]}
                """;

        assertEquals(
                "Invalid workflow dispatch inputs; resource=Workflow,code=unprocessable",
                BuildExecutionService.safeProviderDiagnostic(response));
    }

    @Test
    void redactsCredentialLikeValuesFromProviderDiagnostic() {
        String response = "{\"message\":\"Bearer abc.def token:xyz secret=private\"}";

        String diagnostic = BuildExecutionService.safeProviderDiagnostic(response);

        assertFalse(diagnostic.contains("abc.def"));
        assertFalse(diagnostic.contains("xyz"));
        assertFalse(diagnostic.contains("private"));
        assertFalse(diagnostic.contains("sensitive value omitted"));
    }

    @Test
    void boundsDiagnosticLengthAndHandlesMissingBody() {
        String response = "{\"message\":\"" + "x".repeat(1200) + "\"}";

        assertEquals(1000, BuildExecutionService.safeProviderDiagnostic(response).length());
        assertEquals("No provider response body", BuildExecutionService.safeProviderDiagnostic("  "));
    }
}
