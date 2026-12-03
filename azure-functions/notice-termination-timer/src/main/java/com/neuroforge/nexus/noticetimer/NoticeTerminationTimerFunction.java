package com.neuroforge.nexus.noticetimer;

import com.microsoft.azure.functions.ExecutionContext;
import com.microsoft.azure.functions.annotation.FunctionName;
import com.microsoft.azure.functions.annotation.TimerTrigger;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

public final class NoticeTerminationTimerFunction {
    private static final String DEFAULT_CRON = "0 30 18 * * *";

    @FunctionName("NoticeTerminationTimer")
    public void run(
            @TimerTrigger(
                    name = "timerInfo",
                    schedule = "%NOTICE_TERMINATION_CRON%")
                    String timerInfo,
            ExecutionContext context) {
        String baseUrl = requiredEnvironment("KEYCLOAK_BASE_URL");
        String realm = requiredEnvironment("KEYCLOAK_REALM");
        String tokenPath = "/realms/" + pathEncode(realm) + "/protocol/openid-connect/token";
        URI tokenUri = requireHttps(stripTrailingSlashes(baseUrl) + tokenPath, "KEYCLOAK_BASE_URL");
        URI terminationUri = requireHttps(
                requiredEnvironment("NOTICE_TERMINATION_API_URL"), "NOTICE_TERMINATION_API_URL");

        NoticeTerminationClient client = new NoticeTerminationClient(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
                tokenUri,
                terminationUri,
                requiredEnvironment("KEYCLOAK_CLIENT_ID"),
                requiredEnvironment("KEYCLOAK_CLIENT_SECRET"));
        client.terminateDueNotices();
    }

    static String defaultSchedule() {
        return DEFAULT_CRON;
    }

    static URI requireHttps(String value, String settingName) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(settingName + " must be a valid HTTPS URL");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || uri.getUserInfo() != null) {
            throw new IllegalStateException(settingName + " must be an HTTPS URL without embedded credentials");
        }
        return uri;
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Required application setting is missing: " + name);
        }
        return value;
    }

    private static String stripTrailingSlashes(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }

    private static String pathEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
