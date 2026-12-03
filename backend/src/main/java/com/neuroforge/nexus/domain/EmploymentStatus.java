package com.neuroforge.nexus.domain;

public enum EmploymentStatus {
    ACTIVE,
    IN_NOTICE_PERIOD,
    TERMINATED;

    public boolean canTransitionTo(EmploymentStatus next) {
        return (this == ACTIVE && (next == IN_NOTICE_PERIOD || next == TERMINATED))
                || (this == IN_NOTICE_PERIOD && next == TERMINATED);
    }
}
