package com.neuroforge.nexus.email;

import com.neuroforge.nexus.util.TrailingSlash;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

@Service
public class EmailTemplateService {
    private final String frontendUrl;

    public EmailTemplateService(@Value("${app.frontend-url:http://localhost:4200}") String frontendUrl) {
        this.frontendUrl = TrailingSlash.remove(frontendUrl);
    }

    public EmailContent buildNoticePeriodEmail(String employeeName) {
        String safeName = HtmlUtils.htmlEscape(employeeName);
        String subject = "Employment Status Update - Notice Period";
        String text = """
                Dear %s,

                You have been moved to the status of "Notice Period" as you requested.

                Regards,
                NeuroForge Nexus
                """.formatted(employeeName);
        String html = """
                <!DOCTYPE html>
                <html lang="en"><body>
                <p>Dear %s,</p>
                <p>You have been moved to the status of "Notice Period" as you requested.</p>
                <p>Regards,<br>NeuroForge Nexus</p>
                </body></html>
                """.formatted(safeName);
        return new EmailContent(subject, html, text);
    }

    public EmailContent buildTerminationEmail(String employeeName) {
        String safeName = HtmlUtils.htmlEscape(employeeName);
        String subject = "Employment Termination Notification";
        String text = """
                Dear %s,

                Your employment has been terminated as per the decision of the Administrator.

                Regards,
                NeuroForge Nexus
                """.formatted(employeeName);
        String html = """
                <!DOCTYPE html>
                <html lang="en"><body>
                <p>Dear %s,</p>
                <p>Your employment has been terminated as per the decision of the Administrator.</p>
                <p>Regards,<br>NeuroForge Nexus</p>
                </body></html>
                """.formatted(safeName);
        return new EmailContent(subject, html, text);
    }

    public EmailContent buildRoleChangeEmail(
            String employeeName, String previousRole, String newRole, String effectiveAt, boolean adminTransfer) {
        String safeName = HtmlUtils.htmlEscape(employeeName);
        String safePreviousRole = HtmlUtils.htmlEscape(previousRole);
        String safeNewRole = HtmlUtils.htmlEscape(newRole);
        String safeEffectiveAt = HtmlUtils.htmlEscape(effectiveAt);
        String loginUrl = frontendUrl + "/login";
        String subject = adminTransfer
                ? "NeuroForge Nexus - Administrator Access Transfer"
                : "NeuroForge Nexus - Role Updated";
        String instruction = "Sign out and sign in again to refresh your access.";
        String html = """
                <!DOCTYPE html>
                <html lang="en"><body>
                <p>Hello %s,</p>
                <p>Your role changed from <strong>%s</strong> to <strong>%s</strong>.</p>
                <p>Effective at: %s</p>
                <p>%s</p>
                <p><a href="%s">Sign in to NeuroForge Nexus</a></p>
                <p>Regards,<br>NeuroForge Nexus</p>
                </body></html>
                """.formatted(
                safeName,
                safePreviousRole,
                safeNewRole,
                safeEffectiveAt,
                instruction,
                HtmlUtils.htmlEscape(loginUrl));
        String plain = """
                Hello %s,

                Your role changed from %s to %s.
                Effective at: %s
                %s
                Login URL: %s

                Regards,
                NeuroForge Nexus
                """.formatted(employeeName, previousRole, newRole, effectiveAt, instruction, loginUrl);
        return new EmailContent(subject, html, plain);
    }

    public EmailContent buildAdminTransferInvitationEmail(String registrationUrl) {
        String safeUrl = HtmlUtils.htmlEscape(registrationUrl);
        String subject = "NeuroForge Nexus - Administrator Access Invitation";
        String html = """
                <!DOCTYPE html>
                <html lang="en"><body>
                <p>You have been invited to become the NeuroForge Nexus administrator.</p>
                <p>Use the secure link below to verify your invitation and continue. If you do not already have an account, you will receive a separate Keycloak password setup email.</p>
                <p><a href="%s">Continue administrator transfer</a></p>
                <p>The invitation expires in 24 hours. Administrator access is granted only after you complete registration.</p>
                </body></html>
                """.formatted(safeUrl);
        String plain = """
                You have been invited to become the NeuroForge Nexus administrator.
                Continue using this secure link: %s
                If you do not already have an account, you will receive a separate Keycloak password setup email.
                The invitation expires in 24 hours.
                """.formatted(registrationUrl);
        return new EmailContent(subject, html, plain);
    }

    public record EmailContent(String subject, String htmlBody, String plainTextBody) {
    }
}
