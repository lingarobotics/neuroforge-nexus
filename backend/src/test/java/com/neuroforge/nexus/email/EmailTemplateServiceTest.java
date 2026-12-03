package com.neuroforge.nexus.email;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EmailTemplateServiceTest {
    private final EmailTemplateService templates = new EmailTemplateService("https://app.example.test");

    @Test
    void noticeTemplateUsesRequiredSubjectAndBody() {
        EmailTemplateService.EmailContent content = templates.buildNoticePeriodEmail("Asha");

        assertEquals("Employment Status Update - Notice Period", content.subject());
        assertTrue(content.plainTextBody().contains(
                "You have been moved to the status of \"Notice Period\" as you requested."));
        assertTrue(content.plainTextBody().contains("Dear Asha,"));
    }

    @Test
    void terminationTemplateDoesNotIncludeAdministrativeReason() {
        EmailTemplateService.EmailContent content = templates.buildTerminationEmail("Asha");

        assertEquals("Employment Termination Notification", content.subject());
        assertTrue(content.plainTextBody().contains(
                "Your employment has been terminated as per the decision of the Administrator."));
        assertFalse(content.plainTextBody().toLowerCase().contains("reason"));
    }

    @Test
    void roleChangeEmailIncludesBothRolesTimestampLoginUrlAndReloginInstruction() {
        EmailTemplateService.EmailContent content = templates.buildRoleChangeEmail(
                "Asha", "DEVELOPER", "TESTER", "2026-12-02T15:30+05:30", false);

        assertTrue(content.plainTextBody().contains("DEVELOPER to TESTER"));
        assertTrue(content.plainTextBody().contains("2026-12-02T15:30+05:30"));
        assertTrue(content.plainTextBody().contains("https://app.example.test/login"));
        assertTrue(content.plainTextBody().contains("Sign out and sign in again"));
    }
}
