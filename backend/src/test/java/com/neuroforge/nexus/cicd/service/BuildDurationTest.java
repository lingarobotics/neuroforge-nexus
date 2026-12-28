package com.neuroforge.nexus.cicd.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class BuildDurationTest {
    @Test
    void durationUsesTimestampZoneAndClampsNegativeValues() {
        ZoneId zone = ZoneId.of("America/New_York");
        assertEquals(3_600L, BuildExecutionService.computeDuration(
                LocalDateTime.of(2026, 3, 8, 1, 30), LocalDateTime.of(2026, 3, 8, 3, 30), zone));
        assertEquals(0L, BuildExecutionService.computeDuration(
                LocalDateTime.of(2026, 3, 8, 3, 30), LocalDateTime.of(2026, 3, 8, 1, 30), zone));
        assertEquals(600L, BuildExecutionService.computeDuration(
                LocalDateTime.of(2026, 3, 9, 1, 30), LocalDateTime.of(2026, 3, 9, 1, 40), zone));
        assertNull(BuildExecutionService.computeDuration(null, LocalDateTime.now(), zone));
        assertNull(BuildExecutionService.computeDuration(LocalDateTime.now(), null, zone));
    }
}
