package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class NoticePeriodPolicyTest {
    @Test
    void usesIstCalendarDateAndConfiguredPeriod() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T18:30:00Z"), ZoneOffset.UTC);
        NoticePeriodPolicy policy = new NoticePeriodPolicy(clock, 60, "Asia/Kolkata");

        assertEquals(LocalDate.of(2026, 12, 2), policy.startDate());
        assertEquals(LocalDate.of(2027, 1, 31), policy.expectedLastWorkingDate(policy.startDate()));
    }

    @Test
    void computesConfiguredDefaultLengthWithoutHourArithmetic() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T18:30:00Z"), ZoneOffset.UTC);
        NoticePeriodPolicy policy = new NoticePeriodPolicy(clock, 90, "Asia/Kolkata");

        assertEquals(LocalDate.of(2027, 3, 2), policy.expectedLastWorkingDate(policy.startDate()));
    }

    @Test
    void changesIstCalendarDateAtMidnightBoundary() {
        Clock beforeCutoff = Clock.fixed(Instant.parse("2026-12-01T18:29:59Z"), ZoneOffset.UTC);
        Clock atCutoff = Clock.fixed(Instant.parse("2026-12-01T18:30:00Z"), ZoneOffset.UTC);

        assertEquals(LocalDate.of(2026, 12, 1),
                new NoticePeriodPolicy(beforeCutoff, 90, "Asia/Kolkata").today());
        assertEquals(LocalDate.of(2026, 12, 2),
                new NoticePeriodPolicy(atCutoff, 90, "Asia/Kolkata").today());
    }
}
