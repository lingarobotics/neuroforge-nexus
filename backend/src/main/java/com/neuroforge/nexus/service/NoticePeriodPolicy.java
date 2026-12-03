package com.neuroforge.nexus.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class NoticePeriodPolicy {
    private final int noticePeriodDays;
    private final Clock clock;
    private final ZoneId zone;

    public NoticePeriodPolicy(
            Clock clock,
            @Value("${employment.notice-period-days:90}") int noticePeriodDays,
            @Value("${employment.time-zone:Asia/Kolkata}") String timeZone) {
        if (noticePeriodDays <= 0) {
            throw new IllegalArgumentException("employment.notice-period-days must be greater than zero");
        }
        this.noticePeriodDays = noticePeriodDays;
        this.clock = clock;
        this.zone = ZoneId.of(timeZone);
    }

    public LocalDate startDate() {
        return LocalDate.now(clock.withZone(zone));
    }

    public LocalDateTime localDateTimeNow() {
        return LocalDateTime.now(clock.withZone(zone));
    }

    public OffsetDateTime timestampNow() {
        return OffsetDateTime.now(clock.withZone(zone));
    }

    public LocalDate expectedLastWorkingDate(LocalDate startDate) {
        return startDate.plusDays(noticePeriodDays);
    }

    public int noticePeriodDays() {
        return noticePeriodDays;
    }

    public LocalDate today() {
        return startDate();
    }
}
