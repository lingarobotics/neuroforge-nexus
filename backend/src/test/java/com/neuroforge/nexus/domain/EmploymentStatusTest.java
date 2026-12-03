package com.neuroforge.nexus.domain;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EmploymentStatusTest {
    @Test
    void allowsOnlyTheForwardEmploymentLifecycle() {
        assertTrue(EmploymentStatus.ACTIVE.canTransitionTo(EmploymentStatus.IN_NOTICE_PERIOD));
        assertTrue(EmploymentStatus.ACTIVE.canTransitionTo(EmploymentStatus.TERMINATED));
        assertTrue(EmploymentStatus.IN_NOTICE_PERIOD.canTransitionTo(EmploymentStatus.TERMINATED));
        assertFalse(EmploymentStatus.IN_NOTICE_PERIOD.canTransitionTo(EmploymentStatus.ACTIVE));
        assertFalse(EmploymentStatus.TERMINATED.canTransitionTo(EmploymentStatus.ACTIVE));
        assertFalse(EmploymentStatus.TERMINATED.canTransitionTo(EmploymentStatus.IN_NOTICE_PERIOD));
    }
}
