package com.neuroforge.nexus.domain;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EmploymentStatusTest {
    @Test
    void allowsOnlyTheForwardEmploymentLifecycle() {
        assertTrue(EmploymentStatus.ACTIVE.canTransitionTo(EmploymentStatus.IN_NOTICE_PERIOD));
        assertTrue(EmploymentStatus.IN_NOTICE_PERIOD.canTransitionTo(EmploymentStatus.NOT_EMPLOYED));
        assertFalse(EmploymentStatus.ACTIVE.canTransitionTo(EmploymentStatus.NOT_EMPLOYED));
        assertFalse(EmploymentStatus.IN_NOTICE_PERIOD.canTransitionTo(EmploymentStatus.ACTIVE));
        assertFalse(EmploymentStatus.NOT_EMPLOYED.canTransitionTo(EmploymentStatus.ACTIVE));
        assertFalse(EmploymentStatus.NOT_EMPLOYED.canTransitionTo(EmploymentStatus.IN_NOTICE_PERIOD));
    }
}
