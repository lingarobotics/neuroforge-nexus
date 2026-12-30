package com.neuroforge.nexus.cicd.integration.jenkins;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class JenkinsApiClientPathTest {
    @Test
    void trimsOnlyBoundarySlashesAndKeepsSegmentEncoding() {
        assertEquals("/job/folder/job/my%20job", JenkinsApiClient.toJenkinsJobUriPath("///folder/my job///"));
        assertEquals("/job/a/job/b", JenkinsApiClient.toJenkinsJobUriPath("a/b"));
        assertEquals("/job/a/job/b", JenkinsApiClient.toJenkinsJobUriPath("a//b"));
        assertEquals("", JenkinsApiClient.toJenkinsJobUriPath(""));
        assertEquals("", JenkinsApiClient.toJenkinsJobUriPath("////"));
        assertEquals("/job/a", JenkinsApiClient.toJenkinsJobUriPath("/".repeat(50_000) + "a" + "/".repeat(50_000)));
    }
}
