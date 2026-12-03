package com.neuroforge.nexus.email;

public interface EmailProvider {
    String sendHtmlEmail(String toAddress, String subject, String htmlBody, String plainTextBody);
}
